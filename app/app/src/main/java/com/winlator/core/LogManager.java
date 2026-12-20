package com.winlator.core;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Process;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 统一日志管理器：内存环形缓冲 + 私有目录持久化 + 崩溃与异常退出取证。
 *
 * 日志分三类：
 * 1. 会话事件：App 与容器生命周期、配置、输入链路、组件启停等操作记录；
 * 2. 子进程输出：box64/Wine/音频/渲染等进程的标准输出与错误流；
 * 3. 崩溃取证：未捕获异常堆栈、系统记录的历史退出原因（崩溃、原生崩溃、ANR、内存被杀等）。
 *
 * 持久化目录位于 App 私有目录 filesDir/logs，不依赖外部存储权限；单会话文件超限后轮转归档，
 * 仅保留最近若干份，避免长期占用存储空间。
 */
public final class LogManager {
    public enum Level {
        VERBOSE("V"), DEBUG("D"), INFO("I"), WARN("W"), ERROR("E");

        public final String mark;

        Level(String mark) {
            this.mark = mark;
        }
    }

    private static final String LOG_DIR = "logs";
    private static final String SESSION_FILE = "session.log";
    private static final String CRASH_PREFIX = "crash-";
    private static final String EXIT_PREFIX = "exit-";
    private static final int RING_CAPACITY = 4000;
    private static final long SESSION_FILE_LIMIT = 2L * 1024 * 1024;
    private static final int MAX_ARCHIVE_FILES = 8;

    private static Context appContext;
    private static File logsDir;
    private static File sessionFile;
    private static final Deque<String> ring = new ArrayDeque<>(RING_CAPACITY);
    private static final ReentrantLock writerLock = new ReentrantLock();
    private static ExecutorService ioExecutor;
    private static boolean initialized = false;
    private static final SimpleDateFormat timestampFormat =
            new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT);
    private static final SimpleDateFormat fileStampFormat =
            new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT);

    private LogManager() {}

    public static synchronized void init(@NonNull Context context) {
        if (initialized) return;
        appContext = context.getApplicationContext();
        logsDir = new File(appContext.getFilesDir(), LOG_DIR);
        if (!logsDir.isDirectory()) logsDir.mkdirs();
        sessionFile = new File(logsDir, SESSION_FILE);
        ioExecutor = Executors.newSingleThreadExecutor();
        initialized = true;

        installUncaughtHandler();
        writeSessionHeader();
        captureHistoricalExitReasons();
    }

    // ── 基础写入 ──────────────────────────────────────────────────────────────

    public static void v(String tag, String message) {
        log(Level.VERBOSE, tag, message, null);
    }

    public static void d(String tag, String message) {
        log(Level.DEBUG, tag, message, null);
    }

    public static void i(String tag, String message) {
        log(Level.INFO, tag, message, null);
    }

    public static void w(String tag, String message) {
        log(Level.WARN, tag, message, null);
    }

    public static void w(String tag, String message, Throwable throwable) {
        log(Level.WARN, tag, message, throwable);
    }

    public static void e(String tag, String message) {
        log(Level.ERROR, tag, message, null);
    }

    public static void e(String tag, String message, Throwable throwable) {
        log(Level.ERROR, tag, message, throwable);
    }

    /** 记录子进程的一行输出。errorStream 为 true 时按错误流级别归档。 */
    public static void logProcessLine(String tag, String line, boolean errorStream) {
        if (line == null || line.isEmpty()) return;
        log(errorStream ? Level.WARN : Level.INFO, tag, "[proc] " + line, null);
    }

    /** 记录子进程退出结果：非零退出码按警告归档。 */
    public static void recordExitEvent(String tag, int exitCode, String message) {
        Level level = exitCode == 0 ? Level.INFO : Level.WARN;
        log(level, tag, message + " (exit=" + exitCode + ")", null);
    }

    /** 记录一次未捕获异常，堆栈一并写入会话日志。 */
    public static void recordThrowable(String tag, Throwable throwable) {
        log(Level.ERROR, tag, "uncaught/caught throwable", throwable);
    }

    private static void log(Level level, String tag, String message, @Nullable Throwable throwable) {
        if (!initialized) return;
        String entry = formatEntry(level, tag, message);
        synchronized (ring) {
            ring.addLast(entry);
            while (ring.size() > RING_CAPACITY) ring.removeFirst();
        }
        scheduleWrite(entry);
        if (throwable != null) {
            StringWriter sw = new StringWriter();
            throwable.printStackTrace(new PrintWriter(sw));
            String traceEntry = formatEntry(Level.ERROR, tag, sw.toString().replace("\n", "\n    "));
            synchronized (ring) {
                ring.addLast(traceEntry);
                while (ring.size() > RING_CAPACITY) ring.removeFirst();
            }
            scheduleWrite(traceEntry);
        }
        mirrorToLogcat(level, tag, message);
    }

    @NonNull
    private static String formatEntry(Level level, String tag, String message) {
        String safeTag = tag == null || tag.isEmpty() ? "app" : tag;
        String safeMessage = message == null ? "" : message;
        synchronized (timestampFormat) {
            return "[" + timestampFormat.format(new Date()) + "] " + level.mark + " [" + safeTag + "] " + safeMessage;
        }
    }

    private static void mirrorToLogcat(Level level, String tag, String message) {
        switch (level) {
            case VERBOSE: Log.v("WinRunner", tag + ": " + message); break;
            case DEBUG: Log.d("WinRunner", tag + ": " + message); break;
            case INFO: Log.i("WinRunner", tag + ": " + message); break;
            case WARN: Log.w("WinRunner", tag + ": " + message); break;
            case ERROR: Log.e("WinRunner", tag + ": " + message); break;
        }
    }

    // ── 持久化与轮转 ────────────────────────────────────────────────────────────

    private static void scheduleWrite(String entry) {
        if (ioExecutor == null) return;
        ioExecutor.execute(() -> {
            writerLock.lock();
            try {
                rotateIfNeeded();
                appendToFile(sessionFile, entry + "\n");
            }
            catch (Exception e) {
                Log.w("WinRunner", "persist log failed: " + e.getMessage());
            }
            finally {
                writerLock.unlock();
            }
        });
    }

    private static void appendToFile(File file, String content) throws IOException {
        try (OutputStreamWriter writer = new OutputStreamWriter(
                new FileOutputStream(file, true), StandardCharsets.UTF_8)) {
            writer.write(content);
            writer.flush();
        }
    }

    private static void rotateIfNeeded() {
        if (sessionFile == null || !sessionFile.isFile()) return;
        if (sessionFile.length() <= SESSION_FILE_LIMIT) return;

        String stamp;
        synchronized (fileStampFormat) {
            stamp = fileStampFormat.format(new Date());
        }
        File archive = new File(logsDir, "session-" + stamp + ".log");
        if (!sessionFile.renameTo(archive)) return;

        File[] archives = logsDir.listFiles((dir, name) -> name.startsWith("session-") && name.endsWith(".log"));
        if (archives == null) return;
        List<File> sorted = new ArrayList<>();
        for (File f : archives) sorted.add(f);
        sorted.sort((a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        while (sorted.size() > MAX_ARCHIVE_FILES) {
            File oldest = sorted.remove(0);
            if (!oldest.delete()) break;
        }
    }

    private static void writeSessionHeader() {
        StringBuilder header = new StringBuilder();
        header.append("==== Win-Runner session ====\n");
        header.append("package: ").append(appContext.getPackageName()).append('\n');
        try {
            PackageInfo info = appContext.getPackageManager().getPackageInfo(appContext.getPackageName(), 0);
            header.append("version: ").append(info.versionName).append(" (").append(info.versionCode).append(")\n");
        }
        catch (Exception ignored) {}
        header.append("process pid: ").append(Process.myPid()).append('\n');
        header.append("device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n');
        header.append("android: ").append(Build.VERSION.RELEASE).append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n");
        header.append("abi: ").append(Build.SUPPORTED_ABIS != null && Build.SUPPORTED_ABIS.length > 0
                ? Build.SUPPORTED_ABIS[0] : "unknown").append('\n');
        header.append("java: ").append(System.getProperty("java.vendor")).append(' ')
                .append(System.getProperty("java.version")).append('\n');
        scheduleWrite(header.toString());
    }

    /** 记录一次会话上下文（容器、快捷方式、驱动、分辨率等）。 */
    public static void beginSession(String summary) {
        i("session", "---- session begin: " + summary);
    }

    // ── 崩溃与异常退出取证 ─────────────────────────────────────────────────────

    private static void installUncaughtHandler() {
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            saveCrashReport(throwable);
            e("crash", "app process terminating on thread " + thread.getName(), throwable);
            if (previous != null) previous.uncaughtException(thread, throwable);
        });
    }

    /** 把未捕获异常与最近操作记录写入独立崩溃报告文件，供下次启动后导出。 */
    public static void saveCrashReport(Throwable throwable) {
        if (!initialized) return;
        String stamp;
        synchronized (fileStampFormat) {
            stamp = fileStampFormat.format(new Date());
        }
        File crashFile = new File(logsDir, CRASH_PREFIX + stamp + ".txt");
        StringBuilder body = new StringBuilder();
        body.append("==== App crash report ====\n");
        body.append("time: ").append(new Date()).append('\n');
        body.append("thread: ").append(Thread.currentThread().getName()).append('\n');
        body.append('\n');
        StringWriter sw = new StringWriter();
        throwable.printStackTrace(new PrintWriter(sw));
        body.append(sw);
        body.append("\n==== Recent session log ====\n");
        synchronized (ring) {
            for (String line : ring) body.append(line).append('\n');
        }
        try {
            writerLock.lock();
            appendToFile(crashFile, body.toString());
        }
        catch (Exception e) {
            Log.w("WinRunner", "save crash report failed: " + e.getMessage());
        }
        finally {
            writerLock.unlock();
        }
    }

    /**
     * 读取系统记录的本进程历史退出原因。Android 11 起提供 ApplicationExitInfo，
     * 可捕获 Java 崩溃、原生崩溃、ANR、内存不足被杀等进程退出；原生崩溃堆栈在
     * Android 12 起可通过 getTraceInputStream 读取。
     */
    private static void captureHistoricalExitReasons() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return;
        try {
            ActivityManager am = (ActivityManager) appContext.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return;
            List<ApplicationExitInfo> reasons =
                    am.getHistoricalProcessExitReasons(appContext.getPackageName(), 0, 10);
            if (reasons == null) return;
            for (ApplicationExitInfo info : reasons) {
                String reasonName = describeReason(info.getReason());
                StringBuilder entry = new StringBuilder();
                entry.append("[system exit] ").append(reasonName)
                        .append(" status=").append(info.getStatus())
                        .append(" importance=").append(info.getImportance())
                        .append(" description=").append(info.getDescription() == null ? "" : info.getDescription());
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    try (InputStream trace = info.getTraceInputStream()) {
                        if (trace != null) {
                            String stamp;
                            synchronized (fileStampFormat) {
                                stamp = fileStampFormat.format(new Date(info.getTimestamp()));
                            }
                            File traceFile = new File(logsDir, EXIT_PREFIX + stamp + ".trace");
                            writerLock.lock();
                            try {
                                copyStream(trace, traceFile);
                            }
                            finally {
                                writerLock.unlock();
                            }
                            entry.append(" trace=").append(traceFile.getName());
                        }
                    }
                    catch (Exception ignored) {}
                }
                log(Level.WARN, "system-exit", entry.toString(), null);
            }
        }
        catch (Exception e) {
            w("system-exit", "read historical exit reasons failed", e);
        }
    }

    private static String describeReason(int reason) {
        switch (reason) {
            case ApplicationExitInfo.REASON_EXIT_SELF: return "EXIT_SELF";
            case ApplicationExitInfo.REASON_SIGNALED: return "SIGNALED";
            case ApplicationExitInfo.REASON_LOW_MEMORY: return "LOW_MEMORY";
            case ApplicationExitInfo.REASON_CRASH: return "JAVA_CRASH";
            case ApplicationExitInfo.REASON_CRASH_NATIVE: return "NATIVE_CRASH";
            case ApplicationExitInfo.REASON_ANR: return "ANR";
            case ApplicationExitInfo.REASON_INITIALIZATION_FAILURE: return "INIT_FAILURE";
            case ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE: return "EXCESSIVE_RESOURCE";
            case ApplicationExitInfo.REASON_DEPENDENCY_DIED: return "DEPENDENCY_DIED";
            case ApplicationExitInfo.REASON_OTHER: return "OTHER";
            default: return "UNKNOWN(" + reason + ")";
        }
    }

    private static void copyStream(InputStream in, File target) throws IOException {
        byte[] buffer = new byte[4096];
        try (FileOutputStream out = new FileOutputStream(target)) {
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
            out.flush();
        }
    }

    // ── 查看与导出 ────────────────────────────────────────────────────────────

    public static String recentText() {
        synchronized (ring) {
            StringBuilder sb = new StringBuilder();
            for (String line : ring) sb.append(line).append('\n');
            return sb.toString();
        }
    }

    public static List<File> getLogFiles() {
        List<File> result = new ArrayList<>();
        if (logsDir == null) return result;
        File[] files = logsDir.listFiles();
        if (files == null) return result;
        for (File f : files) {
            if (f.isFile()) result.add(f);
        }
        result.sort((a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        return result;
    }

    /** 读取最近一份会话日志的全文，供导出时附带。 */
    public static String readLatestSessionLog() {
        if (sessionFile == null || !sessionFile.isFile()) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new java.io.FileInputStream(sessionFile), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) sb.append(line).append('\n');
        }
        catch (IOException e) {
            sb.append("(read session log failed: ").append(e.getMessage()).append(")\n");
        }
        return sb.toString();
    }

    /** 合并全部持久化日志（会话归档、崩溃报告、退出堆栈），供历史查看弹窗加载。 */
    public static String readAllPersistedText() {
        StringBuilder sb = new StringBuilder();
        for (File file : getLogFiles()) {
            sb.append("\n==== ").append(file.getName()).append(" ====\n");
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    new java.io.FileInputStream(file), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) sb.append(line).append('\n');
            }
            catch (IOException ignored) {}
        }
        return sb.toString();
    }

    public static void clearLogs() {
        if (!initialized) return;
        synchronized (ring) {
            ring.clear();
        }
        File[] files = logsDir.listFiles();
        if (files != null) {
            for (File f : files) f.delete();
        }
    }

    /**
     * 把会话日志、归档、崩溃报告与历史退出堆栈合并导出到公共文档目录，
     * 便于用户通过文件管理器或聊天工具发送反馈。
     */
    @Nullable
    public static File exportToPublicDocument() {
        if (!initialized) return null;
        File documents = android.os.Environment.getExternalStoragePublicDirectory(
                android.os.Environment.DIRECTORY_DOCUMENTS);
        File targetDir = new File(documents, "WinRunner");
        if (!targetDir.isDirectory()) targetDir.mkdirs();
        String stamp;
        synchronized (fileStampFormat) {
            stamp = fileStampFormat.format(new Date());
        }
        File target = new File(targetDir, "logs-" + stamp + ".txt");
        StringBuilder body = new StringBuilder();
        for (File file : getLogFiles()) {
            body.append("\n==== ").append(file.getName()).append(" ====\n");
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    new java.io.FileInputStream(file), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) body.append(line).append('\n');
            }
            catch (IOException ignored) {}
        }
        try {
            appendToFile(target, body.toString());
            return target;
        }
        catch (IOException e) {
            Log.w("WinRunner", "export logs failed: " + e.getMessage());
            return null;
        }
    }
}
