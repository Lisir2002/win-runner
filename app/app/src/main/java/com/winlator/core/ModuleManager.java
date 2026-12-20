package com.winlator.core;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import com.winlator.container.GraphicsDrivers;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 模块市场核心管理：负责模块索引、下载、校验、安装与卸载。
 *
 * 所有内容只保存在 App 私有目录 filesDir/modules 下：
 *   filesDir/modules/catalog.json                     索引缓存
 *   filesDir/modules/<模块id>/<版本>/<fileName>        已安装模块包
 *   filesDir/modules/<模块id>/<版本>/content/          需要解包使用的模块内容
 *
 * 模块索引托管在 GitHub 仓库 modules/index.json，模块包放在 GitHub Release；
 * 远程索引不可用时按「本地缓存 -> APK 内置目录」回退，离线也能看到目录。
 */
public abstract class ModuleManager {
    public static final String CATALOG_URL = "https://raw.githubusercontent.com/Lisir2002/win-runner/main/modules/index.json";
    public static final String ASSET_CATALOG = "modules_catalog.json";
    private static final String TAG = "WinRunnerModules";
    private static final String USER_AGENT = "WinRunner-ModuleMarket";
    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 30000;

    public static final String CATEGORY_RUNTIME = "runtime";
    public static final String CATEGORY_COMPONENT = "component";
    public static final String CATEGORY_DRIVER = "driver";

    public static class Module {
        public String id = "";
        public String name = "";
        public String category = "";
        public String version = "";
        public String fileName = "";
        public String sha256 = "";
        public String url = "";
        public String description = "";
        public long size;
        public boolean required;
        public boolean unpack;

        public static Module fromJson(JSONObject object) {
            Module module = new Module();
            module.id = object.optString("id");
            module.name = object.optString("name");
            module.category = object.optString("category");
            module.version = object.optString("version");
            module.fileName = object.optString("fileName");
            module.sha256 = object.optString("sha256");
            module.url = object.optString("url");
            module.description = object.optString("description");
            module.size = object.optLong("size", 0);
            module.required = object.optBoolean("required", false);
            module.unpack = object.optBoolean("unpack", false);
            return module;
        }
    }

    public interface DownloadCallback {
        void onProgress(int percent);
        void onComplete(boolean success, String error);
    }

    public interface CatalogCallback {
        void onResult(ArrayList<Module> modules, boolean fromNetwork, String error);
    }

    private static final Object LOCK = new Object();
    private static ArrayList<Module> memoryCatalog;
    private static ExecutorService ioExecutor;
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    private static ExecutorService getExecutor() {
        synchronized (LOCK) {
            if (ioExecutor == null) ioExecutor = Executors.newFixedThreadPool(3);
            return ioExecutor;
        }
    }

    private static File getCatalogCacheFile(Context context) {
        return new File(getModulesDir(context), "catalog.json");
    }

    public static File getModulesDir(Context context) {
        File dir = new File(context.getFilesDir(), "modules");
        if (!dir.isDirectory()) dir.mkdirs();
        return dir;
    }

    private static String readFully(InputStream inputStream) throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
            StringBuilder builder = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) builder.append(line).append('\n');
            return builder.toString();
        }
    }

    private static ArrayList<Module> parseCatalog(String json) {
        if (TextUtils.isEmpty(json)) return null;
        try {
            JSONObject root = new JSONObject(json);
            JSONArray array = root.optJSONArray("modules");
            if (array == null) return null;
            ArrayList<Module> modules = new ArrayList<>();
            for (int i = 0; i < array.length(); i++) {
                JSONObject object = array.optJSONObject(i);
                if (object == null) continue;
                Module module = Module.fromJson(object);
                if (!module.id.isEmpty()) modules.add(module);
            }
            return modules.isEmpty() ? null : modules;
        }
        catch (Exception e) {
            return null;
        }
    }

    private static ArrayList<Module> readDiskCatalog(Context context) {
        File cacheFile = getCatalogCacheFile(context);
        if (cacheFile.isFile()) {
            try (FileInputStream in = new FileInputStream(cacheFile)) {
                ArrayList<Module> modules = parseCatalog(readFully(in));
                if (modules != null) return modules;
            }
            catch (Exception ignored) {}
        }
        try (InputStream in = context.getAssets().open(ASSET_CATALOG)) {
            return parseCatalog(readFully(in));
        }
        catch (Exception e) {
            return null;
        }
    }

    /** 同步获取当前可用目录（内存 -> 本地缓存 -> APK 内置），不会发起网络请求。 */
    public static ArrayList<Module> getCatalog(Context context) {
        Context appContext = context.getApplicationContext();
        synchronized (LOCK) {
            if (memoryCatalog != null) return new ArrayList<>(memoryCatalog);
        }
        ArrayList<Module> modules = readDiskCatalog(appContext);
        synchronized (LOCK) {
            memoryCatalog = modules;
        }
        return modules != null ? new ArrayList<>(modules) : new ArrayList<>();
    }

    /** 访问 GitHub 刷新索引，成功后写入本地缓存并更新内存目录。 */
    public static ArrayList<Module> refreshCatalogSync(Context context) throws IOException {
        Context appContext = context.getApplicationContext();
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection)new URL(CATALOG_URL).openConnection();
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", USER_AGENT);
            connection.setRequestProperty("Cache-Control", "no-cache");
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) throw new IOException("HTTP " + code);
            String json = readFully(connection.getInputStream());
            ArrayList<Module> modules = parseCatalog(json);
            if (modules == null) throw new IOException("索引格式无效");
            File catalogFile = getCatalogCacheFile(appContext);
            File tmpFile = new File(catalogFile.getPath() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmpFile)) {
                out.write(json.getBytes(StandardCharsets.UTF_8));
            }
            if (catalogFile.exists()) catalogFile.delete();
            if (!tmpFile.renameTo(catalogFile)) tmpFile.delete();
            synchronized (LOCK) {
                memoryCatalog = modules;
            }
            return new ArrayList<>(modules);
        }
        finally {
            if (connection != null) connection.disconnect();
        }
    }

    public static void refreshCatalog(Context context, CatalogCallback callback) {
        Context appContext = context.getApplicationContext();
        getExecutor().execute(() -> {
            ArrayList<Module> modules = null;
            String error = null;
            boolean fromNetwork = false;
            try {
                modules = refreshCatalogSync(appContext);
                fromNetwork = true;
            }
            catch (Exception e) {
                error = e.getMessage() != null ? e.getMessage() : "网络请求失败";
            }
            final ArrayList<Module> result = modules != null ? modules : getCatalog(appContext);
            final boolean finalFromNetwork = fromNetwork;
            final String finalError = error;
            MAIN_HANDLER.post(() -> {
                if (callback != null) callback.onResult(result, finalFromNetwork, finalError);
            });
        });
    }

    public static Module findModule(Context context, String id) {
        if (id == null) return null;
        for (Module module : getCatalog(context)) {
            if (module.id.equals(id)) return module;
        }
        return null;
    }

    public static File getInstallRoot(Context context, String id) {
        return new File(getModulesDir(context), id);
    }

    public static File getInstallDir(Context context, Module module) {
        return new File(getInstallRoot(context, module.id), module.version);
    }

    private static boolean isInstallDirValid(File dir, Module module) {
        if (!dir.isDirectory()) return false;
        if (module.unpack) {
            File contentDir = new File(dir, "content");
            String[] names = contentDir.list();
            return contentDir.isDirectory() && names != null && names.length > 0;
        }
        File file = new File(dir, module.fileName);
        return file.isFile() && file.length() > 0;
    }

    /** 模块在磁盘上存在任一可用版本即视为已安装。 */
    public static boolean isInstalled(Context context, String id) {
        Module module = findModule(context, id);
        if (module != null) {
            File root = getInstallRoot(context, id);
            File current = new File(root, module.version);
            if (isInstallDirValid(current, module)) return true;
        }
        File root = getInstallRoot(context, id);
        File[] dirs = root.listFiles();
        if (dirs == null) return false;
        for (File dir : dirs) {
            if (!dir.isDirectory()) continue;
            String[] names = dir.list();
            if (names != null && names.length > 0) return true;
        }
        return false;
    }

    /** 返回已安装的版本号；未安装返回 null。优先返回与目录版本一致的目录名。 */
    public static String getInstalledVersion(Context context, String id) {
        Module module = findModule(context, id);
        File root = getInstallRoot(context, id);
        if (module != null) {
            File current = new File(root, module.version);
            if (isInstallDirValid(current, module)) return module.version;
        }
        File[] dirs = root.listFiles();
        if (dirs == null) return null;
        String version = null;
        for (File dir : dirs) {
            if (!dir.isDirectory()) continue;
            String[] names = dir.list();
            if (names == null || names.length == 0) continue;
            version = dir.getName();
        }
        return version;
    }

    /** 获取已安装模块包文件（未安装或非解包类模块的包不存在时返回 null）。 */
    public static File getModuleFile(Context context, String id) {
        Module module = findModule(context, id);
        if (module == null) return null;
        ArrayList<File> candidates = new ArrayList<>();
        File current = new File(getInstallDir(context, module), module.fileName);
        candidates.add(current);
        File[] dirs = getInstallRoot(context, id).listFiles();
        if (dirs != null) {
            for (File dir : dirs) {
                if (dir.isDirectory()) candidates.add(new File(dir, module.fileName));
            }
        }
        for (File file : candidates) {
            if (file.isFile() && file.length() > 0) return file;
        }
        return null;
    }

    /** 获取已安装模块的解包目录（仅 unpack=true 的模块，如 cnc-ddraw）。 */
    public static File getModuleContentDir(Context context, String id) {
        Module module = findModule(context, id);
        if (module == null) return null;
        File[] dirs = getInstallRoot(context, id).listFiles();
        if (dirs != null) {
            for (File dir : dirs) {
                File contentDir = new File(dir, "content");
                if (contentDir.isDirectory()) return contentDir;
            }
        }
        File preferred = new File(getInstallDir(context, module), "content");
        return preferred.isDirectory() ? preferred : null;
    }

    public static String getRecommendedDriverModuleId(Context context) {
        String defaultDriver = GraphicsDrivers.getDefaultDriver(context);
        String vulkanDriver = GraphicsDrivers.parseIdentifiers(defaultDriver)[0];
        if (GraphicsDrivers.TURNIP.equals(vulkanDriver)) return "driver-turnip";
        return "driver-vortek";
    }

    /**
     * 返回缺失的必备模块：目录中标记 required 的模块，加上当前设备默认 GPU 所需的 Vulkan 驱动模块。
     */
    public static ArrayList<Module> getMissingRequiredModules(Context context) {
        ArrayList<Module> missing = new ArrayList<>();
        String deviceDriverModuleId = getRecommendedDriverModuleId(context);
        for (Module module : getCatalog(context)) {
            boolean needed = module.required || module.id.equals(deviceDriverModuleId);
            if (needed && !isInstalled(context, module.id)) missing.add(module);
        }
        return missing;
    }

    /** 把代码里的旧资源路径映射为模块 id，未迁移到模块市场的资源返回 null。 */
    public static String moduleIdForAssetPath(String assetPath) {
        if (assetPath == null) return null;
        String path = assetPath.startsWith("/") ? assetPath.substring(1) : assetPath;
        if (path.equals("rootfs.tzst")) return "runtime-rootfs";
        if (path.equals("rootfs_patches.tzst")) return "runtime-rootfs-patches";
        if (path.equals("container_pattern.tzst")) return "runtime-container-pattern";
        if (path.equals("pulseaudio.tzst")) return "runtime-pulseaudio";
        if (path.startsWith("box64/box64-") && path.endsWith(".tzst")) return "runtime-box64";
        if (path.startsWith("wincomponents/") && path.endsWith(".tzst")) {
            String name = path.substring("wincomponents/".length(), path.length() - ".tzst".length());
            if (!name.isEmpty() && !name.contains("/")) return "component-wincomponent-" + name;
        }
        if (path.startsWith("graphics_driver/") && path.endsWith(".tzst")) {
            String file = path.substring("graphics_driver/".length());
            int dash = file.indexOf('-');
            if (dash > 0) {
                String name = file.substring(0, dash).toLowerCase(Locale.ENGLISH);
                if (name.equals("turnip") || name.equals("virgl") || name.equals("zink") || name.equals("vortek") || name.equals("gladio")) {
                    return "driver-" + name;
                }
            }
        }
        if (path.startsWith("dxwrapper/") && path.endsWith(".tzst")) {
            String name = path.substring("dxwrapper/".length(), path.length() - ".tzst".length());
            if (name.equals("dxvk-2.4.1") || name.equals("dxvk-1.10.3") || name.equals("vkd3d-2.14.1") ||
                name.equals("d7vk-1.11") || name.equals("d8vk-1.0")) {
                return "component-" + name;
            }
        }
        return null;
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) deleteRecursively(child);
            }
        }
        file.delete();
    }

    /** 卸载模块：删除该模块在私有目录下的全部版本与内容。 */
    public static boolean removeModule(Context context, String id) {
        File root = getInstallRoot(context.getApplicationContext(), id);
        if (!root.exists()) return true;
        deleteRecursively(root);
        return !root.exists();
    }

    public static long getInstalledTotalBytes(Context context) {
        return getDirSize(getModulesDir(context.getApplicationContext()), true);
    }

    private static long getDirSize(File dir, boolean excludeCatalog) {
        if (dir == null || !dir.isDirectory()) return 0;
        long total = 0;
        File[] children = dir.listFiles();
        if (children == null) return 0;
        for (File child : children) {
            if (excludeCatalog && child.isFile() && (child.getName().equals("catalog.json") || child.getName().equals("catalog.json.tmp"))) continue;
            if (child.isDirectory()) total += getDirSize(child, false);
            else total += child.length();
        }
        return total;
    }

    public static String formatSize(long bytes) {
        if (bytes >= 1024L * 1024L * 1024L) return String.format(Locale.ENGLISH, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
        if (bytes >= 1024L * 1024L) return String.format(Locale.ENGLISH, "%.1f MB", bytes / (1024.0 * 1024.0));
        if (bytes >= 1024L) return String.format(Locale.ENGLISH, "%.0f KB", bytes / 1024.0);
        return bytes + " B";
    }

    public static String sha256(File file) {
        try (FileInputStream in = new FileInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) digest.update(buffer, 0, read);
            byte[] result = digest.digest();
            StringBuilder builder = new StringBuilder();
            for (byte b : result) builder.append(String.format(Locale.ENGLISH, "%02x", b));
            return builder.toString();
        }
        catch (Exception e) {
            return null;
        }
    }

    private static boolean extractPackage(Context context, Module module, File packageFile, File contentDir) {
        deleteRecursively(contentDir);
        if (!contentDir.mkdirs()) return false;
        boolean success = TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, packageFile, contentDir);
        if (!success) deleteRecursively(contentDir);
        return success;
    }

    /**
     * 异步下载并安装模块：下载到 .part 临时文件 -> 校验 SHA-256 -> 原子重命名 -> 必要时解包。
     * 回调统一在主线程触发。
     */
    public static void downloadModule(Context context, Module module, DownloadCallback callback) {
        Context appContext = context.getApplicationContext();
        getExecutor().execute(() -> {
            File installDir = null;
            File partFile = null;
            try {
                if (module.url == null || module.url.isEmpty()) throw new IOException("模块地址为空");
                installDir = new File(getInstallRoot(appContext, module.id), module.version);
                if (!installDir.isDirectory() && !installDir.mkdirs()) throw new IOException("无法创建模块目录");
                File targetFile = new File(installDir, module.fileName);
                partFile = new File(installDir, module.fileName + ".part");
                if (partFile.exists()) partFile.delete();

                HttpURLConnection connection = (HttpURLConnection)new URL(module.url).openConnection();
                connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
                connection.setReadTimeout(READ_TIMEOUT_MS);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestProperty("User-Agent", USER_AGENT);
                try {
                    int code = connection.getResponseCode();
                    if (code != HttpURLConnection.HTTP_OK) throw new IOException("HTTP " + code);
                    long total = connection.getContentLengthLong();
                    if (total <= 0) total = module.size;
                    long downloaded = 0;
                    long lastPercent = -1;
                    try (InputStream in = new BufferedInputStream(connection.getInputStream(), 64 * 1024);
                         FileOutputStream out = new FileOutputStream(partFile)) {
                        byte[] buffer = new byte[64 * 1024];
                        int read;
                        while ((read = in.read(buffer)) != -1) {
                            out.write(buffer, 0, read);
                            downloaded += read;
                            if (total > 0) {
                                int percent = (int)Math.min(100, (downloaded * 100L) / total);
                                if (percent != lastPercent) {
                                    lastPercent = percent;
                                    final int progress = percent;
                                    MAIN_HANDLER.post(() -> {
                                        if (callback != null) callback.onProgress(progress);
                                    });
                                }
                            }
                        }
                        out.flush();
                    }
                    if (total > 0 && downloaded != total && module.size > 0 && downloaded != module.size) {
                        // 服务器未返回 Content-Length 时 total 取的是目录 size，只做宽松判断，最终以 SHA-256 为准
                    }
                }
                finally {
                    connection.disconnect();
                }

                if (!TextUtils.isEmpty(module.sha256)) {
                    String actual = sha256(partFile);
                    if (actual == null || !actual.equalsIgnoreCase(module.sha256)) {
                        throw new IOException("SHA-256 校验失败");
                    }
                }

                if (targetFile.exists()) targetFile.delete();
                if (!partFile.renameTo(targetFile)) throw new IOException("无法保存模块文件");
                partFile = null;

                if (module.unpack) {
                    File contentDir = new File(installDir, "content");
                    if (!extractPackage(appContext, module, targetFile, contentDir)) throw new IOException("模块解包失败");
                }

                // 清理该模块的旧版本目录，保证磁盘上只保留当前版本
                File moduleRoot = getInstallRoot(appContext, module.id);
                File[] dirs = moduleRoot.listFiles();
                if (dirs != null) {
                    for (File dir : dirs) {
                        if (dir.isDirectory() && !dir.equals(installDir)) deleteRecursively(dir);
                    }
                }

                MAIN_HANDLER.post(() -> {
                    if (callback != null) callback.onComplete(true, null);
                });
            }
            catch (Exception e) {
                if (partFile != null && partFile.exists()) partFile.delete();
                if (installDir != null && installDir.isDirectory()) {
                    File[] children = installDir.listFiles();
                    if (children == null || children.length == 0) installDir.delete();
                }
                final String message = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                MAIN_HANDLER.post(() -> {
                    if (callback != null) callback.onComplete(false, message);
                });
            }
        });
    }

    public static List<String> getCategoryOrder() {
        return Collections.unmodifiableList(java.util.Arrays.asList(CATEGORY_RUNTIME, CATEGORY_COMPONENT, CATEGORY_DRIVER));
    }
}
