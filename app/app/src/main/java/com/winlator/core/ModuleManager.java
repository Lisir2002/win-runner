package com.winlator.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import com.winlator.R;
import com.winlator.container.GraphicsDrivers;

import org.json.JSONArray;
import org.json.JSONObject;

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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 模块市场核心管理：负责模块索引、下载队列、校验、安装与卸载。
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
    private static final String USER_AGENT = "WinRunner-ModuleMarket";
    private static final String PREFS_NAME = "module_market";
    private static final String PREF_CONCURRENCY = "download_concurrency";
    private static final int DEFAULT_CONCURRENCY = 3;
    private static final int MAX_CONCURRENCY = 5;
    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 30000;
    private static final int PROBE_TIMEOUT_MS = 3000;
    private static final int PROBE_LATCH_MS = 4000;

    public static final String CATEGORY_RUNTIME = "runtime";
    public static final String CATEGORY_COMPONENT = "component";
    public static final String CATEGORY_DRIVER = "driver";
    public static final String CATEGORY_APP = "app";

    public static final String INSTALL_TYPE_PORTABLE = "portable";
    public static final String INSTALL_TYPE_INSTALLER = "installer";

    /**
     * 内置下载加速前缀，按备选顺序排列；空串代表 GitHub 直连，作为最后兜底。
     * 索引中的 mirrors 字段可在运行时追加/前置额外线路，不需要发版即可调整。
     */
    private static final String[] DEFAULT_MIRROR_PREFIXES = {
            "https://gh-proxy.com/",
            "https://gh-proxy.org/",
            "https://ghproxy.net/",
            "https://ghfast.top/",
            "https://github.moeyy.xyz/",
            "https://gh.llkk.cc/",
            ""
    };

    public enum DownloadState {
        IDLE, QUEUED, DOWNLOADING, PAUSED, COMPLETED, FAILED
    }

    public static class Module {
        public String id = "";
        public String name = "";
        public String category = "";
        public String version = "";
        public String fileName = "";
        public String sha256 = "";
        public String url = "";
        public String description = "";
        public String installType = INSTALL_TYPE_PORTABLE;
        public String installDir = "";
        public String executable = "";
        public String license = "";
        public long size;
        public boolean required;
        public boolean unpack;
        public boolean experimental;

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
            module.installType = normalizeInstallType(object.optString("installType", ""));
            module.installDir = object.optString("installDir", "");
            module.executable = object.optString("executable", "");
            module.license = object.optString("license", "");
            module.experimental = object.optBoolean("experimental", INSTALL_TYPE_INSTALLER.equals(module.installType));
            return module;
        }

        public static String normalizeInstallType(String value) {
            if (value != null && value.trim().equalsIgnoreCase(INSTALL_TYPE_INSTALLER)) return INSTALL_TYPE_INSTALLER;
            return INSTALL_TYPE_PORTABLE;
        }

        public boolean isApp() {
            return CATEGORY_APP.equals(category);
        }

        public boolean isInstaller() {
            return INSTALL_TYPE_INSTALLER.equals(installType);
        }
    }

    public interface DownloadCallback {
        void onProgress(int percent);
        void onComplete(boolean success, String error);
        default void onState(DownloadState state) {}
    }

    public interface CatalogCallback {
        void onResult(ArrayList<Module> modules, boolean fromNetwork, String error);
    }

    private static final Object LOCK = new Object();
    private static ArrayList<Module> memoryCatalog;
    private static ArrayList<String> memoryCategoryOrder;
    private static HashMap<String, String> memoryCategoryNames;
    private static ArrayList<String> mirrorPrefixes;
    private static ArrayList<String> rankedRoutes;

    private static final Object QUEUE_LOCK = new Object();
    private static final HashMap<String, DownloadTask> tasks = new HashMap<>();
    private static final ArrayList<DownloadTask> pending = new ArrayList<>();
    private static final ArrayList<DownloadTask> active = new ArrayList<>();
    private static Thread dispatcherThread;

    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    private static class DownloadTask {
        Context context;
        Module module;
        DownloadCallback callback;
        DownloadState state = DownloadState.IDLE;
        int progress;
        long downloadedBytes;
        long totalBytes;
        long startedAt;
        volatile boolean paused;
        volatile boolean cancelled;
        volatile HttpURLConnection connection;
    }

    // ---------- 目录与索引 ----------

    private static SharedPreferences getPrefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static File getModulesDir(Context context) {
        File dir = new File(context.getFilesDir(), "modules");
        if (!dir.isDirectory()) dir.mkdirs();
        return dir;
    }

    private static File getCatalogCacheFile(Context context) {
        return new File(getModulesDir(context), "catalog.json");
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
            parseRootExtras(root);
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

    /** 解析索引中的分类定义与可选镜像线路，缺失时保留内置默认值。 */
    private static void parseRootExtras(JSONObject root) {
        JSONArray categories = root.optJSONArray("categories");
        LinkedHashMap<String, String> names = new LinkedHashMap<>();
        ArrayList<String> order = new ArrayList<>();
        if (categories != null) {
            for (int i = 0; i < categories.length(); i++) {
                JSONObject object = categories.optJSONObject(i);
                if (object == null) continue;
                String id = object.optString("id");
                if (id.isEmpty()) continue;
                order.add(id);
                names.put(id, object.optString("name", id));
            }
        }
        JSONArray mirrors = root.optJSONArray("mirrors");
        ArrayList<String> prefixes = new ArrayList<>();
        if (mirrors != null) {
            for (int i = 0; i < mirrors.length(); i++) {
                String prefix = mirrors.optString(i);
                if (!prefix.isEmpty() && !prefixes.contains(prefix)) prefixes.add(prefix);
            }
        }
        synchronized (LOCK) {
            memoryCategoryOrder = order;
            memoryCategoryNames = new HashMap<>(names);
            mirrorPrefixes = prefixes;
        }
    }

    /** 分类顺序：索引 categories 定义优先；未定义时按模块在目录中的首次出现顺序推导。 */
    public static List<String> getCategoryOrder(Context context) {
        synchronized (LOCK) {
            if (memoryCategoryOrder != null && !memoryCategoryOrder.isEmpty()) {
                return new ArrayList<>(memoryCategoryOrder);
            }
            ArrayList<String> order = new ArrayList<>();
            for (Module module : getCatalog(context)) {
                if (!order.contains(module.category)) order.add(module.category);
            }
            if (order.isEmpty()) order.addAll(java.util.Arrays.asList(CATEGORY_RUNTIME, CATEGORY_COMPONENT, CATEGORY_DRIVER, CATEGORY_APP));
            return order;
        }
    }

    /** 分类显示名：索引定义优先，其次内置中文名映射，最后返回原始 id。 */
    public static String getCategoryName(Context context, String category) {
        synchronized (LOCK) {
            if (memoryCategoryNames != null && memoryCategoryNames.containsKey(category)) {
                return memoryCategoryNames.get(category);
            }
        }
        switch (category) {
            case CATEGORY_RUNTIME:
                return context.getString(R.string.module_category_runtime);
            case CATEGORY_COMPONENT:
                return context.getString(R.string.module_category_component);
            case CATEGORY_DRIVER:
                return context.getString(R.string.module_category_driver);
            case CATEGORY_APP:
                return context.getString(R.string.module_category_app);
            default:
                return category;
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
        String json = fetchCatalogJson();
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

    private static String fetchCatalogJson() throws IOException {
        List<String> routes = getRankedRoutes(CATALOG_URL);
        IOException lastError = null;
        for (String prefix : routes) {
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(resolveUrl(CATALOG_URL, prefix)).openConnection();
                connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
                connection.setReadTimeout(READ_TIMEOUT_MS);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestProperty("User-Agent", USER_AGENT);
                connection.setRequestProperty("Cache-Control", "no-cache");
                int code = connection.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK) throw new IOException("HTTP " + code);
                String json = readFully(connection.getInputStream());
                if (TextUtils.isEmpty(json)) throw new IOException("索引内容为空");
                return json;
            }
            catch (IOException e) {
                lastError = e;
            }
            finally {
                if (connection != null) connection.disconnect();
            }
        }
        throw lastError != null ? lastError : new IOException("索引请求失败");
    }

    private static List<String> buildCandidatePrefixes() {
        ArrayList<String> candidates = new ArrayList<>();
        synchronized (LOCK) {
            if (mirrorPrefixes != null) candidates.addAll(mirrorPrefixes);
        }
        for (String prefix : DEFAULT_MIRROR_PREFIXES) {
            if (!candidates.contains(prefix)) candidates.add(prefix);
        }
        return candidates;
    }

    private static String resolveUrl(String originalUrl, String prefix) {
        return TextUtils.isEmpty(prefix) ? originalUrl : prefix + originalUrl;
    }

    private static class RouteProbe {
        final String prefix;
        final long ttfb;

        RouteProbe(String prefix, long ttfb) {
            this.prefix = prefix;
            this.ttfb = ttfb;
        }
    }

    /** 并发探测各线路首字节延迟，返回按延迟从低到高排序的前缀列表，失败线路排在末尾。 */
    private static ArrayList<String> getRankedRoutes(String originalUrl) {
        synchronized (LOCK) {
            if (rankedRoutes != null) return new ArrayList<>(rankedRoutes);
        }
        List<String> candidates = buildCandidatePrefixes();
        List<RouteProbe> probes = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch latch = new CountDownLatch(candidates.size());
        for (String prefix : candidates) {
            Thread thread = new Thread(() -> {
                HttpURLConnection connection = null;
                try {
                    connection = (HttpURLConnection) new URL(resolveUrl(originalUrl, prefix)).openConnection();
                    connection.setConnectTimeout(PROBE_TIMEOUT_MS);
                    connection.setReadTimeout(PROBE_TIMEOUT_MS);
                    connection.setInstanceFollowRedirects(true);
                    connection.setRequestProperty("User-Agent", USER_AGENT);
                    connection.setRequestProperty("Range", "bytes=0-1023");
                    long start = System.currentTimeMillis();
                    int code = connection.getResponseCode();
                    long ttfb = System.currentTimeMillis() - start;
                    if (code == HttpURLConnection.HTTP_OK || code == HttpURLConnection.HTTP_PARTIAL) {
                        probes.add(new RouteProbe(prefix, ttfb));
                    }
                }
                catch (Exception ignored) {}
                finally {
                    if (connection != null) connection.disconnect();
                    latch.countDown();
                }
            }, "module-route-probe");
            thread.setDaemon(true);
            thread.start();
        }
        try {
            latch.await(PROBE_LATCH_MS, TimeUnit.MILLISECONDS);
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        probes.sort((a, b) -> Long.compare(a.ttfb, b.ttfb));
        ArrayList<String> ranked = new ArrayList<>();
        for (RouteProbe probe : probes) ranked.add(probe.prefix);
        for (String prefix : candidates) if (!ranked.contains(prefix)) ranked.add(prefix);
        synchronized (LOCK) {
            rankedRoutes = ranked;
        }
        return new ArrayList<>(ranked);
    }

    public static void refreshCatalog(Context context, CatalogCallback callback) {
        Context appContext = context.getApplicationContext();
        new Thread(() -> {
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
        }).start();
    }

    public static Module findModule(Context context, String id) {
        if (id == null) return null;
        for (Module module : getCatalog(context)) {
            if (module.id.equals(id)) return module;
        }
        return null;
    }

    // ---------- 安装状态 ----------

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

    /** 暂存目录与分片文件不计入已安装状态，避免未完成的下载干扰版本识别。 */
    private static boolean isStagingName(String name) {
        return name != null && (name.startsWith(".") || name.endsWith(".part"));
    }

    /** 模块在磁盘上存在任一可用版本即视为已安装。 */
    public static boolean isInstalled(Context context, String id) {
        Module module = findModule(context, id);
        if (module != null) {
            File current = getInstallDir(context, module);
            if (isInstallDirValid(current, module)) return true;
        }
        File root = getInstallRoot(context, id);
        File[] dirs = root.listFiles();
        if (dirs == null) return false;
        for (File dir : dirs) {
            if (!dir.isDirectory() || isStagingName(dir.getName())) continue;
            String[] names = dir.list();
            if (names != null) {
                for (String name : names) {
                    if (!isStagingName(name)) return true;
                }
            }
        }
        return false;
    }

    /** 返回已安装的版本号；未安装返回 null。 */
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
            if (!dir.isDirectory() || isStagingName(dir.getName())) continue;
            String[] names = dir.list();
            if (names == null) {
                continue;
            }
            boolean hasContent = false;
            for (String name : names) {
                if (!isStagingName(name)) {
                    hasContent = true;
                    break;
                }
            }
            if (hasContent) version = dir.getName();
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
                if (!isStagingName(dir.getName())) candidates.add(new File(dir, module.fileName));
            }
        }
        for (File file : candidates) {
            if (file.isFile() && file.length() > 0) return file;
        }
        return null;
    }

    /** 获取已安装模块的解包目录（仅 unpack=true 的模块，如 cnc-ddraw 或绿色应用）。 */
    public static File getModuleContentDir(Context context, String id) {
        Module module = findModule(context, id);
        if (module == null) return null;
        File preferred = new File(getInstallDir(context, module), "content");
        if (preferred.isDirectory()) return preferred;
        File[] dirs = getInstallRoot(context, id).listFiles();
        if (dirs != null) {
            for (File dir : dirs) {
                if (isStagingName(dir.getName())) continue;
                File contentDir = new File(dir, "content");
                if (contentDir.isDirectory()) return contentDir;
            }
        }
        return null;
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

    // ---------- 路径映射 ----------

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

    // ---------- 下载队列 ----------

    public static int getConcurrency(Context context) {
        int value = getPrefs(context).getInt(PREF_CONCURRENCY, DEFAULT_CONCURRENCY);
        return Math.max(1, Math.min(MAX_CONCURRENCY, value));
    }

    public static void setConcurrency(Context context, int concurrency) {
        int value = Math.max(1, Math.min(MAX_CONCURRENCY, concurrency));
        getPrefs(context).edit().putInt(PREF_CONCURRENCY, value).apply();
    }

    public static DownloadState getState(String id) {
        synchronized (QUEUE_LOCK) {
            DownloadTask task = tasks.get(id);
            return task == null ? DownloadState.IDLE : task.state;
        }
    }

    public static int getActiveCount() {
        synchronized (QUEUE_LOCK) {
            return active.size();
        }
    }

    public static int getQueuedCount() {
        synchronized (QUEUE_LOCK) {
            return pending.size();
        }
    }

    private static File installDirFor(DownloadTask task) {
        return new File(getInstallRoot(task.context, task.module.id), task.module.version);
    }

    /** 下载与解包的暂存目录，与正式安装目录同级；校验通过前不改动正式目录。 */
    private static File stagingDirFor(DownloadTask task) {
        return new File(getInstallRoot(task.context, task.module.id), ".staging-" + task.module.version);
    }

    private static File partFile(DownloadTask task) {
        return new File(stagingDirFor(task), task.module.fileName + ".part");
    }

    private static File stagedPackageFile(DownloadTask task) {
        return new File(stagingDirFor(task), task.module.fileName);
    }

    /** 校验暂存目录内的包体或解包内容是否完整可用。 */
    private static boolean stagingContentValid(File stagingDir, Module module) {
        if (module.unpack) {
            File contentDir = new File(stagingDir, "content");
            String[] names = contentDir.list();
            return contentDir.isDirectory() && names != null && names.length > 0;
        }
        File packageFile = new File(stagingDir, module.fileName);
        return packageFile.isFile() && packageFile.length() > 0;
    }

    public static void downloadModule(Context context, Module module, DownloadCallback callback) {
        enqueueDownload(context, module, callback);
    }

    public static void enqueueDownload(Context context, Module module, DownloadCallback callback) {
        if (context == null || module == null || TextUtils.isEmpty(module.id)) return;
        synchronized (QUEUE_LOCK) {
            DownloadTask task = tasks.get(module.id);
            if (task == null) {
                task = new DownloadTask();
                task.module = module;
                tasks.put(module.id, task);
            }
            task.context = context.getApplicationContext();
            task.callback = callback;
            if (task.state == DownloadState.DOWNLOADING || task.state == DownloadState.QUEUED) return;
            pending.remove(task);
            pending.add(task);
            task.state = DownloadState.QUEUED;
            ensureDispatcherLocked();
        }
    }

    public static void resume(String id) {
        synchronized (QUEUE_LOCK) {
            DownloadTask task = tasks.get(id);
            if (task == null) return;
            task.paused = false;
            task.cancelled = false;
            pending.remove(task);
            if (!active.contains(task)) {
                pending.add(task);
                task.state = DownloadState.QUEUED;
            }
            ensureDispatcherLocked();
        }
    }

    public static void pause(String id) {
        synchronized (QUEUE_LOCK) {
            DownloadTask task = tasks.get(id);
            if (task == null) return;
            task.paused = true;
            if (task.connection != null) task.connection.disconnect();
        }
    }

    public static void cancel(String id) {
        synchronized (QUEUE_LOCK) {
            DownloadTask task = tasks.get(id);
            if (task == null) return;
            task.cancelled = true;
            pending.remove(task);
            if (task.connection != null) task.connection.disconnect();
        }
    }

    /**
     * 把指定模块提到最前：槽位已满时按优先级挤掉一个正在下载的任务。
     * 优先级评分：必备模块 2 分，可选模块 1 分；同分时优先挤掉更早开始的任务。
     */
    public static void prioritize(Context context, String id) {
        synchronized (QUEUE_LOCK) {
            DownloadTask task = tasks.get(id);
            if (task == null || active.contains(task)) return;
            pending.remove(task);

            if (active.size() < getConcurrency(context)) {
                pending.add(0, task);
                task.state = DownloadState.QUEUED;
                return;
            }

            DownloadTask victim = pickVictim();
            if (victim != null) {
                active.remove(victim);
                pending.add(0, victim);
                victim.paused = true;
                victim.cancelled = false;
                if (victim.connection != null) victim.connection.disconnect();
                victim.state = DownloadState.QUEUED;
            }
            pending.add(0, task);
            task.state = DownloadState.QUEUED;
            ensureDispatcherLocked();
        }
    }

    private static DownloadTask pickVictim() {
        DownloadTask victim = null;
        for (DownloadTask task : active) {
            int score = priorityScore(task);
            if (victim == null || score < priorityScore(victim) ||
                (score == priorityScore(victim) && task.startedAt < victim.startedAt)) {
                victim = task;
            }
        }
        return victim;
    }

    private static int priorityScore(DownloadTask task) {
        return task.module.required ? 2 : 1;
    }

    private static void ensureDispatcherLocked() {
        if (dispatcherThread == null || !dispatcherThread.isAlive()) {
            dispatcherThread = new Thread(ModuleManager::dispatchLoop, "module-download-dispatcher");
            dispatcherThread.start();
        }
    }

    private static void dispatchLoop() {
        while (true) {
            synchronized (QUEUE_LOCK) {
                active.removeIf((task) -> task.state == DownloadState.COMPLETED ||
                        task.state == DownloadState.FAILED || task.state == DownloadState.IDLE || task.state == DownloadState.PAUSED);
                Context context = active.isEmpty() ? (pending.isEmpty() ? null : pending.get(0).context) : active.get(0).context;
                while (context != null && active.size() < getConcurrency(context) && !pending.isEmpty()) {
                    DownloadTask task = pending.remove(0);
                    if (task.state == DownloadState.QUEUED || task.state == DownloadState.PAUSED || task.state == DownloadState.FAILED) {
                        task.state = DownloadState.DOWNLOADING;
                        active.add(task);
                        startWorker(task);
                    }
                }
            }
            try {
                Thread.sleep(250);
            }
            catch (InterruptedException e) {
                return;
            }
        }
    }

    private static void startWorker(DownloadTask task) {
        task.startedAt = System.currentTimeMillis();
        task.paused = false;
        task.cancelled = false;
        Thread worker = new Thread(() -> runWorker(task), "module-download-" + task.module.id);
        worker.start();
    }

    private static void runWorker(DownloadTask task) {
        Module module = task.module;
        File installDir = installDirFor(task);
        File stagingDir = stagingDirFor(task);
        File part = partFile(task);
        FileOutputStream out = null;
        List<String> routes = getRankedRoutes(module.url);
        IOException lastError = null;

        try {
            if (stagingDir.isDirectory() && !part.exists()) deleteRecursively(stagingDir);
            if (!stagingDir.isDirectory() && !stagingDir.mkdirs()) throw new IOException("无法创建模块目录");

            for (String route : routes) {
                if (task.cancelled || task.paused) break;
                long existing = part.exists() ? part.length() : 0;
                HttpURLConnection connection = null;
                try {
                    connection = (HttpURLConnection) new URL(resolveUrl(module.url, route)).openConnection();
                    connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
                    connection.setReadTimeout(READ_TIMEOUT_MS);
                    connection.setInstanceFollowRedirects(true);
                    connection.setRequestProperty("User-Agent", USER_AGENT);
                    if (existing > 0) connection.setRequestProperty("Range", "bytes=" + existing + "-");

                    int code = connection.getResponseCode();
                    if (code == HttpURLConnection.HTTP_OK && existing > 0) {
                        existing = 0;
                        deleteRecursively(part);
                    }
                    if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                        throw new IOException("HTTP " + code);
                    }
                    task.connection = connection;
                    out = new FileOutputStream(part, existing > 0);
                    long remaining = connection.getContentLengthLong();
                    long total = module.size > 0 ? module.size : (existing + Math.max(remaining, 0));
                    task.totalBytes = total;
                    long downloaded = existing;

                    byte[] buffer = new byte[64 * 1024];
                    int read;
                    InputStream inStream = connection.getInputStream();
                    while ((read = inStream.read(buffer)) != -1) {
                        if (task.cancelled || task.paused) break;
                        out.write(buffer, 0, read);
                        downloaded += read;
                        task.downloadedBytes = downloaded;
                        task.progress = total > 0 ? (int)Math.min(100, downloaded * 100L / total) : 0;
                        final int progress = task.progress;
                        notifyCallback(task, () -> {
                            if (task.callback != null) task.callback.onProgress(progress);
                        });
                    }
                    out.flush();
                    lastError = null;
                    break;
                }
                catch (IOException e) {
                    lastError = e;
                    if (out != null) {
                        try { out.close(); } catch (IOException ignored) {}
                        out = null;
                    }
                    task.connection = null;
                }
                finally {
                    if (connection != null) connection.disconnect();
                }
            }
            if (lastError != null) throw lastError;

            if (task.cancelled) {
                deleteRecursively(stagingDir);
                task.state = DownloadState.IDLE;
                notifyComplete(task, false, "已取消");
            }
            else if (task.paused) {
                task.state = DownloadState.PAUSED;
                notifyState(task, DownloadState.PAUSED);
            }
            else {
                if (!TextUtils.isEmpty(module.sha256)) {
                    String actual = sha256(part);
                    if (actual == null || !actual.equalsIgnoreCase(module.sha256)) throw new IOException("SHA-256 校验失败");
                }

                File stagedPackage = stagedPackageFile(task);
                if (!part.renameTo(stagedPackage)) throw new IOException("无法保存模块文件");
                if (module.unpack) {
                    File stagedContent = new File(stagingDir, "content");
                    if (!extractPackage(stagedPackage, stagedContent)) throw new IOException("模块解包失败");
                }
                if (!stagingContentValid(stagingDir, module)) throw new IOException("模块内容校验失败");

                // 暂存内容校验通过后再替换正式目录；同级目录改名在同一文件系统内完成。
                if (installDir.exists()) deleteRecursively(installDir);
                if (!stagingDir.renameTo(installDir)) throw new IOException("模块安装目录替换失败");

                File moduleRoot = getInstallRoot(task.context, module.id);
                File[] dirs = moduleRoot.listFiles();
                if (dirs != null) {
                    for (File dir : dirs) {
                        if (dir.isDirectory() && !dir.equals(installDir)) deleteRecursively(dir);
                    }
                }
                task.state = DownloadState.COMPLETED;
                notifyState(task, DownloadState.COMPLETED);
                notifyComplete(task, true, null);
            }
        }
        catch (Exception e) {
            if (task.cancelled) {
                deleteRecursively(stagingDir);
                task.state = DownloadState.IDLE;
                notifyComplete(task, false, "已取消");
            }
            else if (task.paused) {
                task.state = DownloadState.PAUSED;
                notifyState(task, DownloadState.PAUSED);
            }
            else {
                deleteRecursively(stagingDir);
                task.state = DownloadState.FAILED;
                notifyComplete(task, false, e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
            }
        }
        finally {
            try {
                if (out != null) out.close();
            }
            catch (IOException ignored) {}
            if (task.connection != null) task.connection.disconnect();
            synchronized (QUEUE_LOCK) {
                active.remove(task);
            }
        }
    }

    private static void notifyCallback(DownloadTask task, Runnable runnable) {
        MAIN_HANDLER.post(() -> {
            if (task.callback != null) runnable.run();
        });
    }

    private static void notifyState(DownloadTask task, DownloadState state) {
        MAIN_HANDLER.post(() -> {
            if (task.callback != null) task.callback.onState(state);
        });
    }

    private static void notifyComplete(DownloadTask task, boolean success, String error) {
        MAIN_HANDLER.post(() -> {
            if (task.callback != null) task.callback.onComplete(success, error);
        });
    }

    private static boolean extractPackage(File packageFile, File contentDir) {
        deleteRecursively(contentDir);
        if (!contentDir.mkdirs()) return false;
        boolean success = TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, packageFile, contentDir);
        if (!success) deleteRecursively(contentDir);
        return success;
    }

    // ---------- 卸载与工具 ----------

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

    /** 卸载模块：取消下载任务并删除该模块在私有目录下的全部版本与内容。 */
    public static boolean removeModule(Context context, String id) {
        synchronized (QUEUE_LOCK) {
            DownloadTask task = tasks.remove(id);
            if (task != null) {
                task.cancelled = true;
                pending.remove(task);
                active.remove(task);
                if (task.connection != null) task.connection.disconnect();
            }
        }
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

}
