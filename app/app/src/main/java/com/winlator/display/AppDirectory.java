package com.winlator.display;

import android.content.Context;

import com.winlator.R;
import com.winlator.container.Container;
import com.winlator.container.Shortcut;
import com.winlator.core.BuiltinAppManager;
import com.winlator.core.FileUtils;
import com.winlator.core.ModuleManager;
import com.winlator.win32.MSLink;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 应用目录：统一维护系统应用、外部应用（桌面快捷方式、开始菜单快捷方式、内置应用模块）
 * 以及最近使用/收藏分组，系统应用的 presentation 字段决定是否走原生页面。
 */
public class AppDirectory {
    private static final int MAX_RECENT = 12;
    private static final String EXTRA_RECENT = "recentApps";
    private static final String EXTRA_FAVORITES = "favoriteApps";
    private static final Pattern WINDOWS_PATH_PATTERN = Pattern.compile(
            "([A-Za-z]:[\\\\/][^,|<>\"\\r\\n]+?\\.(exe|dll|ico))\\s*,?\\s*(\\d+)?", Pattern.CASE_INSENSITIVE);

    private final Context context;
    private final Container container;
    private final ArrayList<AppDescriptor> apps = new ArrayList<>();

    public AppDirectory(Context context, Container container) {
        this.context = context.getApplicationContext();
        this.container = container;
        rebuild();
    }

    public void rebuild() {
        apps.clear();
        LinkedHashSet<String> seenIds = new LinkedHashSet<>();
        LinkedHashSet<String> seenTargets = new LinkedHashSet<>();
        addSystemApps(seenIds, seenTargets);
        addBuiltinApps(seenIds, seenTargets);
        addShortcutApps(seenIds, seenTargets);
    }

    private void addApp(AppDescriptor app, LinkedHashSet<String> seenIds, LinkedHashSet<String> seenTargets) {
        if (app == null || app.appId == null || app.appId.isEmpty()) return;
        if (seenIds.contains(app.appId)) return;
        String targetKey = (app.executable + "|" + app.arguments).toLowerCase(Locale.ROOT);
        boolean trackTarget = app.presentation == AppDescriptor.Presentation.WINE_WINDOW && !app.executable.isEmpty();
        if (trackTarget && seenTargets.contains(targetKey)) return;
        seenIds.add(app.appId);
        if (trackTarget) seenTargets.add(targetKey);
        apps.add(app);
    }

    private static boolean isInternalWineApp(String name, String executable, String arguments) {
        String normalizedName = name != null ? name.toLowerCase(Locale.ROOT) : "";
        String normalizedExecutable = basename(executable).toLowerCase(Locale.ROOT);
        String normalizedArguments = arguments != null ? arguments.toLowerCase(Locale.ROOT) : "";
        if (normalizedName.contains("wine gecko") || normalizedName.contains("wine mono")
                || normalizedName.contains("internet explorer") || normalizedName.contains("wordpad")
                || normalizedName.contains("winemine") || normalizedName.contains("gpuinfo")
                || normalizedName.contains("test direct3d") || normalizedName.equals("computer")) {
            return true;
        }
        if (normalizedExecutable.equals("iexplore.exe") || normalizedExecutable.equals("write.exe")
                || normalizedExecutable.equals("winemine.exe") || normalizedExecutable.equals("gpuinfo.exe")
                || normalizedExecutable.equals("testd3d.exe")) {
            return true;
        }
        return normalizedExecutable.equals("control.exe")
                && (normalizedArguments.contains("install_mono") || normalizedArguments.contains("install_gecko"));
    }

    private void addSystemApps(LinkedHashSet<String> seenIds, LinkedHashSet<String> seenTargets) {
        addApp(new AppDescriptor("system:files", context.getString(R.string.app_files), AppDescriptor.Kind.SYSTEM,
                AppDescriptor.Presentation.NATIVE, R.drawable.ic_app_files,
                "C:\\windows\\wfm.exe", "", "", NativeAppRegistry.PAGE_CONTAINER_FILES, ""), seenIds, seenTargets);
        addApp(new AppDescriptor("system:info", context.getString(R.string.app_system_info), AppDescriptor.Kind.SYSTEM,
                AppDescriptor.Presentation.NATIVE, R.drawable.ic_app_info,
                "C:\\windows\\system32\\taskmgr.exe", "", "", NativeAppRegistry.PAGE_CONTAINER_INFO, ""), seenIds, seenTargets);
        addApp(new AppDescriptor("system:notepad", context.getString(R.string.app_notepad), AppDescriptor.Kind.SYSTEM,
                AppDescriptor.Presentation.WINE_WINDOW, R.drawable.ic_app_notepad,
                "C:\\windows\\notepad.exe", "", "notepad.exe", null, ""), seenIds, seenTargets);
        addApp(new AppDescriptor("system:regedit", context.getString(R.string.app_regedit), AppDescriptor.Kind.SYSTEM,
                AppDescriptor.Presentation.WINE_WINDOW, R.drawable.ic_app_regedit,
                "C:\\windows\\regedit.exe", "", "regedit.exe", null, ""), seenIds, seenTargets);
        addApp(new AppDescriptor("system:winecfg", context.getString(R.string.app_winecfg), AppDescriptor.Kind.SYSTEM,
                AppDescriptor.Presentation.WINE_WINDOW, R.drawable.ic_app_winecfg,
                "C:\\windows\\system32\\winecfg.exe", "", "winecfg.exe", null, ""), seenIds, seenTargets);
        addApp(new AppDescriptor("system:taskmgr", context.getString(R.string.app_taskmgr), AppDescriptor.Kind.SYSTEM,
                AppDescriptor.Presentation.WINE_WINDOW, R.drawable.ic_app_taskmgr,
                "C:\\windows\\system32\\taskmgr.exe", "", "taskmgr.exe", null, ""), seenIds, seenTargets);
        addApp(new AppDescriptor("system:cmd", context.getString(R.string.app_cmd), AppDescriptor.Kind.SYSTEM,
                AppDescriptor.Presentation.WINE_WINDOW, R.drawable.ic_app_cmd,
                "C:\\windows\\system32\\cmd.exe", "", "cmd.exe", null, ""), seenIds, seenTargets);
    }

    private void addBuiltinApps(LinkedHashSet<String> seenIds, LinkedHashSet<String> seenTargets) {
        JSONObject records = BuiltinAppManager.getRecords(container);
        Iterator<String> keys = records.keys();
        while (keys.hasNext()) {
            String moduleId = keys.next();
            JSONObject record = records.optJSONObject(moduleId);
            if (record == null) continue;
            String target = record.optString("target", "");
            if (target.isEmpty()) continue;
            ModuleManager.Module module = ModuleManager.findModule(context, moduleId);
            String displayName = module != null ? module.name : moduleId;
            String installType = record.optString("installType", ModuleManager.INSTALL_TYPE_PORTABLE);
            String executable = "";
            if (ModuleManager.INSTALL_TYPE_INSTALLER.equals(installType)) {
                executable = toDosPath(target);
            }
            else if (module != null && module.executable != null && !module.executable.trim().isEmpty()) {
                executable = toDosPath(target + "/" + module.executable.trim().replace('\\', '/'));
            }
            else {
                executable = findExecutableInTarget(target);
            }
            if (executable.isEmpty()) continue;
            AppDescriptor app = new AppDescriptor("builtin:" + moduleId, displayName, AppDescriptor.Kind.EXTERNAL,
                    AppDescriptor.Presentation.WINE_WINDOW, 0,
                    executable, "", basename(executable), null, target);
            app.builtin = true;
            addApp(app, seenIds, seenTargets);
        }
    }

    private String findExecutableInTarget(String target) {
        File dir = new File(container.getRootDir(), ".wine/drive_c/" + target);
        if (!dir.isDirectory()) return "";
        File found = findExecutable(dir, 0, target);
        if (found == null) return "";
        String relative = found.getAbsolutePath().substring(new File(container.getRootDir(), ".wine/drive_c").getAbsolutePath().length() + 1);
        return toDosPath(relative.replace(File.separatorChar, '/'));
    }

    private File findExecutable(File dir, int depth, String hint) {
        if (depth > 2 || dir == null || !dir.isDirectory()) return null;
        File[] files = dir.listFiles();
        if (files == null) return null;
        String hintLower = hint.toLowerCase(Locale.ROOT);
        File fallback = null;
        for (File file : files) {
            if (!file.isFile()) continue;
            String lower = file.getName().toLowerCase(Locale.ROOT);
            if (!lower.endsWith(".exe")) continue;
            if (lower.contains("unins")) continue;
            if (lower.contains(hintLower) || hintLower.contains(stripExe(lower))) return file;
            if (fallback == null) fallback = file;
        }
        if (fallback != null) return fallback;
        for (File file : files) {
            if (file.isDirectory()) {
                File child = findExecutable(file, depth + 1, hint);
                if (child != null) return child;
            }
        }
        return null;
    }

    private void addShortcutApps(LinkedHashSet<String> seenIds, LinkedHashSet<String> seenTargets) {
        ArrayList<File> dirs = new ArrayList<>();
        dirs.add(new File(container.getUserDir(), "Desktop"));
        dirs.add(container.getStartMenuDir());
        dirs.add(new File(container.getUserDir(), "AppData/Roaming/Microsoft/Windows/Start Menu/Programs"));
        for (File dir : dirs) {
            scanShortcutDir(dir, 0, seenIds, seenTargets);
        }
    }

    private void scanShortcutDir(File dir, int depth, LinkedHashSet<String> seenIds, LinkedHashSet<String> seenTargets) {
        if (depth > 5 || dir == null || !dir.isDirectory()) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File file : files) {
            if (file.isDirectory()) {
                scanShortcutDir(file, depth + 1, seenIds, seenTargets);
                continue;
            }
            String lower = file.getName().toLowerCase(Locale.ROOT);
            if (lower.endsWith(".desktop")) {
                addDesktopShortcut(file, seenIds, seenTargets);
            }
            else if (lower.endsWith(".lnk")) {
                addLnkShortcut(file, seenIds, seenTargets);
            }
        }
    }

    private void addDesktopShortcut(File file, LinkedHashSet<String> seenIds, LinkedHashSet<String> seenTargets) {
        try {
            Shortcut shortcut = new Shortcut(container, file);
            if (shortcut.path == null || shortcut.path.isEmpty()) return;
            String name = shortcut.name;
            String appId = "ext:desktop:" + name.toLowerCase(Locale.ROOT);
            AppDescriptor app = new AppDescriptor(appId, name, AppDescriptor.Kind.EXTERNAL, AppDescriptor.Presentation.WINE_WINDOW,
                    0, shortcut.path, shortcut.getExtra("execArgs"), shortcut.wmClass, null, file.getAbsolutePath());
            app.internal = isInternalWineApp(name, shortcut.path, shortcut.getExtra("execArgs"));
            if (shortcut.icon != null) app.resolvedIcon = shortcut.icon;
            if (shortcut.iconFile != null) app.iconPath = shortcut.iconFile.getAbsolutePath();
            addApp(app, seenIds, seenTargets);
        }
        catch (Exception ignored) {}
    }

    private void addLnkShortcut(File file, LinkedHashSet<String> seenIds, LinkedHashSet<String> seenTargets) {
        try {
            LnkMeta meta = parseLnkMeta(file);
            if (meta == null || meta.targetPath == null || meta.targetPath.isEmpty()) return;
            String name = stripExtension(file.getName());
            if (name.isEmpty()) name = file.getName();
            String executable = meta.targetPath.replace('/', '\\');
            String appId = "ext:lnk:" + file.getAbsolutePath().toLowerCase(Locale.ROOT);
            AppDescriptor app = new AppDescriptor(appId, name, AppDescriptor.Kind.EXTERNAL, AppDescriptor.Presentation.WINE_WINDOW,
                    0, executable, meta.arguments, basename(executable), null, file.getAbsolutePath());
            app.internal = isInternalWineApp(name, executable, meta.arguments);
            if (meta.iconLocation != null && !meta.iconLocation.isEmpty()) {
                app.iconPath = meta.iconLocation;
                app.iconIndex = meta.iconIndex;
            }
            addApp(app, seenIds, seenTargets);
        }
        catch (Exception ignored) {}
    }

    private LnkMeta parseLnkMeta(File file) {
        MSLink.LinkInfo info = MSLink.extractLinkInfo(file);
        byte[] bytes = FileUtils.read(file);
        LnkMeta meta = new LnkMeta();
        if (info != null) {
            meta.targetPath = info.targetPath != null ? info.targetPath : "";
            meta.arguments = info.arguments != null ? info.arguments : "";
            meta.iconLocation = info.iconLocation != null ? info.iconLocation : "";
            meta.iconIndex = info.iconIndex;
        }
        if (bytes != null) {
            Matcher matcher = WINDOWS_PATH_PATTERN.matcher(new String(bytes, StandardCharsets.UTF_16LE));
            collectPaths(matcher, meta);
            matcher = WINDOWS_PATH_PATTERN.matcher(new String(bytes, StandardCharsets.ISO_8859_1));
            collectPaths(matcher, meta);
        }
        if (meta.targetPath.isEmpty()) return null;
        return meta;
    }

    private void collectPaths(Matcher matcher, LnkMeta meta) {
        while (matcher.find()) {
            String path = matcher.group(1);
            String suffix = matcher.group(2);
            String indexText = matcher.group(3);
            int index = indexText != null ? parseIntSafe(indexText) : -1;
            if (suffix != null && suffix.equalsIgnoreCase("exe")) {
                if (meta.targetPath.isEmpty()) meta.targetPath = path;
            }
            else if (meta.iconLocation.isEmpty()) {
                meta.iconLocation = path;
                meta.iconIndex = index;
            }
        }
    }

    private static int parseIntSafe(String value) {
        try {
            return Integer.parseInt(value);
        }
        catch (NumberFormatException e) {
            return -1;
        }
    }

    public File resolveHostFile(String windowsPath) {
        if (windowsPath == null || windowsPath.trim().isEmpty()) return null;
        File existingFile = new File(windowsPath);
        if (existingFile.isFile()) return existingFile;
        String normalized = windowsPath.replace('/', '\\').trim();
        String drivePrefix = "";
        if (normalized.length() >= 2 && normalized.charAt(1) == ':') {
            drivePrefix = normalized.substring(0, 2);
            normalized = normalized.substring(2);
        }
        if (!normalized.startsWith("\\")) normalized = "\\" + normalized;
        if (!drivePrefix.isEmpty() && !drivePrefix.equalsIgnoreCase("C:")) return null;
        File driveC = new File(container.getRootDir(), ".wine/drive_c");
        return new File(driveC, normalized);
    }

    public File resolveIconHostFile(AppDescriptor app) {
        if (app == null) return null;
        File iconFile = resolveHostFile(app.iconPath);
        if (iconFile != null && iconFile.isFile()) return iconFile;
        File executableFile = resolveHostFile(app.executable);
        if (executableFile != null && executableFile.isFile()) return executableFile;
        if (iconFile != null && !iconFile.isFile()) {
            File parent = executableFile != null ? executableFile.getParentFile() : null;
            if (parent != null) {
                File relative = new File(parent, app.iconPath.replace('/', File.separatorChar));
                if (relative.isFile()) return relative;
            }
            File system32 = new File(container.getRootDir(), ".wine/drive_c/windows/system32");
            File systemFile = new File(system32, basename(app.iconPath));
            if (systemFile.isFile()) return systemFile;
        }
        return executableFile;
    }

    private static String toDosPath(String relativePath) {
        String normalized = relativePath.replace('\\', '/');
        while (normalized.startsWith("/")) normalized = normalized.substring(1);
        return "C:\\" + normalized.replace('/', '\\');
    }

    private static String basename(String path) {
        if (path == null) return "";
        String normalized = path.replace('/', '\\');
        int index = normalized.lastIndexOf('\\');
        return index >= 0 ? normalized.substring(index + 1) : normalized;
    }

    private static String stripExe(String name) {
        return name.endsWith(".exe") ? name.substring(0, name.length() - 4) : name;
    }

    private static String stripExtension(String name) {
        int index = name.lastIndexOf('.');
        return index > 0 ? name.substring(0, index) : name;
    }

    public ArrayList<AppDescriptor> getAllApps() {
        return new ArrayList<>(apps);
    }

    public ArrayList<AppDescriptor> getSystemApps() {
        ArrayList<AppDescriptor> result = new ArrayList<>();
        for (AppDescriptor app : apps) if (app.isSystem()) result.add(app);
        return result;
    }

    public ArrayList<AppDescriptor> getExternalApps() {
        ArrayList<AppDescriptor> result = new ArrayList<>();
        for (AppDescriptor app : apps) if (!app.isSystem() && !app.isInternal()) result.add(app);
        return result;
    }

    public ArrayList<AppDescriptor> getInternalApps() {
        ArrayList<AppDescriptor> result = new ArrayList<>();
        for (AppDescriptor app : apps) if (app.isInternal()) result.add(app);
        return result;
    }

    public AppDescriptor findById(String appId) {
        if (appId == null) return null;
        for (AppDescriptor app : apps) if (app.appId.equals(appId)) return app;
        return null;
    }

    public AppDescriptor findByClassName(String className) {
        if (className == null || className.isEmpty()) return null;
        for (AppDescriptor app : apps) {
            if (app.usableInWine() && app.matchesClassName(className)) return app;
        }
        return null;
    }

    public AppDescriptor findByExecutableName(String executableName) {
        if (executableName == null || executableName.isEmpty()) return null;
        String lower = executableName.toLowerCase(Locale.ROOT);
        for (AppDescriptor app : apps) {
            if (app.usableInWine() && app.getExecutableName().equals(lower)) return app;
        }
        return null;
    }

    public ArrayList<AppDescriptor> search(String query) {
        if (query == null || query.trim().isEmpty()) return getAllApps();
        String lower = query.trim().toLowerCase(Locale.ROOT);
        ArrayList<AppDescriptor> result = new ArrayList<>();
        for (AppDescriptor app : apps) {
            if (app.name.toLowerCase(Locale.ROOT).contains(lower) || app.appId.toLowerCase(Locale.ROOT).contains(lower)) {
                result.add(app);
            }
        }
        return result;
    }

    // ---------- 最近使用与收藏分组（持久化到容器 extras） ----------

    private ArrayList<String> readIdList(String extraKey) {
        ArrayList<String> result = new ArrayList<>();
        String raw = container.getExtra(extraKey, "");
        if (raw.isEmpty()) return result;
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                String id = array.optString(i, "");
                if (!id.isEmpty() && !result.contains(id)) result.add(id);
            }
        }
        catch (JSONException ignored) {}
        return result;
    }

    private void writeIdList(String extraKey, ArrayList<String> ids) {
        JSONArray array = new JSONArray();
        for (String id : ids) array.put(id);
        container.putExtra(extraKey, ids.isEmpty() ? null : array.toString());
        container.saveData();
    }

    public void recordRecent(String appId) {
        if (appId == null || appId.isEmpty()) return;
        if (!appId.startsWith("system:") && !appId.startsWith("ext:") && !appId.startsWith("builtin:")) return;
        if (findById(appId) == null) return;
        ArrayList<String> recent = readIdList(EXTRA_RECENT);
        recent.remove(appId);
        recent.add(0, appId);
        while (recent.size() > MAX_RECENT) recent.remove(recent.size() - 1);
        writeIdList(EXTRA_RECENT, recent);
    }

    public ArrayList<AppDescriptor> getRecentApps() {
        ArrayList<AppDescriptor> result = new ArrayList<>();
        for (String id : readIdList(EXTRA_RECENT)) {
            AppDescriptor app = findById(id);
            if (app != null) result.add(app);
        }
        return result;
    }

    public boolean isFavorite(String appId) {
        return readIdList(EXTRA_FAVORITES).contains(appId);
    }

    public boolean toggleFavorite(String appId) {
        ArrayList<String> favorites = readIdList(EXTRA_FAVORITES);
        boolean nowFavorite;
        if (favorites.contains(appId)) {
            favorites.remove(appId);
            nowFavorite = false;
        }
        else {
            favorites.add(appId);
            nowFavorite = true;
        }
        writeIdList(EXTRA_FAVORITES, favorites);
        return nowFavorite;
    }

    public ArrayList<AppDescriptor> getFavoriteApps() {
        ArrayList<AppDescriptor> result = new ArrayList<>();
        for (String id : readIdList(EXTRA_FAVORITES)) {
            AppDescriptor app = findById(id);
            if (app != null) result.add(app);
        }
        return result;
    }

    private static class LnkMeta {
        String targetPath = "";
        String arguments = "";
        String iconLocation = "";
        int iconIndex = -1;
    }
}
