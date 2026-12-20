package com.winlator.core;

import android.content.Context;

import com.winlator.container.Container;
import com.winlator.container.ContainerManager;
import com.winlator.xenvironment.RootFS;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashSet;

/**
 * 应用内置管理：把模块市场「应用内置」分类里已下载的应用放进容器 Wine 前缀。
 *
 * 容器 extras 中保存两类数据：
 *   builtinApps       用户勾选的应用模块 id（逗号分隔）
 *   builtinAppRecords 已注入记录 JSON，形如 {"模块id":{"version":"1.0.0","target":"Program Files/应用","installType":"portable"}}
 *
 * 绿色版（portable）优先用硬链接把模块内容链接到容器的 drive_c，同一文件系统下几乎不额外占用空间，
 * 硬链接失败时回退为复制；安装版（installer）只把安装包复制到容器桌面，由用户进入容器后手动运行。
 */
public abstract class BuiltinAppManager {
    public static final String EXTRA_SELECTED = "builtinApps";
    public static final String EXTRA_RECORDS = "builtinAppRecords";

    public static class ApplyResult {
        public int applied;
        public int upToDate;
        public int removed;
        public int skipped;
        public int failed;
        public long linkedFiles;
        public long linkedBytes;
        public long copiedFiles;
        public long copiedBytes;
        public final ArrayList<String> errors = new ArrayList<>();
        public final ArrayList<String> skippedNames = new ArrayList<>();
    }

    private static class CopyStats {
        long linkedFiles;
        long linkedBytes;
        long copiedFiles;
        long copiedBytes;

        void mergeInto(ApplyResult result) {
            result.linkedFiles += linkedFiles;
            result.linkedBytes += linkedBytes;
            result.copiedFiles += copiedFiles;
            result.copiedBytes += copiedBytes;
        }
    }

    // ---------- 目录与已选应用 ----------

    public static ArrayList<ModuleManager.Module> getAppModules(Context context) {
        ArrayList<ModuleManager.Module> result = new ArrayList<>();
        for (ModuleManager.Module module : ModuleManager.getCatalog(context)) {
            if (module.isApp()) result.add(module);
        }
        return result;
    }

    public static ArrayList<ModuleManager.Module> getDownloadedAppModules(Context context) {
        ArrayList<ModuleManager.Module> result = new ArrayList<>();
        for (ModuleManager.Module module : getAppModules(context)) {
            if (ModuleManager.isInstalled(context, module.id)) result.add(module);
        }
        return result;
    }

    public static ArrayList<String> parseIds(String value) {
        ArrayList<String> ids = new ArrayList<>();
        if (value == null || value.isEmpty()) return ids;
        String[] parts = value.split(",");
        for (String part : parts) {
            String id = part.trim();
            if (!id.isEmpty() && !ids.contains(id)) ids.add(id);
        }
        return ids;
    }

    public static String joinIds(Collection<String> ids) {
        StringBuilder builder = new StringBuilder();
        if (ids != null) {
            for (String id : ids) {
                if (id == null) continue;
                String trimmed = id.trim();
                if (trimmed.isEmpty()) continue;
                if (builder.length() > 0) builder.append(',');
                builder.append(trimmed);
            }
        }
        return builder.toString();
    }

    public static ArrayList<String> getSelectedIds(Container container) {
        return parseIds(container.getExtra(EXTRA_SELECTED, ""));
    }

    public static void setSelectedIds(Container container, Collection<String> ids) {
        String joined = joinIds(ids);
        container.putExtra(EXTRA_SELECTED, joined.isEmpty() ? null : joined);
    }

    public static JSONObject getRecords(Container container) {
        String raw = container.getExtra(EXTRA_RECORDS, "");
        if (raw.isEmpty()) return new JSONObject();
        try {
            return new JSONObject(raw);
        }
        catch (JSONException e) {
            return new JSONObject();
        }
    }

    public static String getAppliedVersion(Container container, String moduleId) {
        JSONObject record = getRecords(container).optJSONObject(moduleId);
        return record != null ? record.optString("version", "") : "";
    }

    /** 模块市场里已下载的版本比容器内已注入的版本新，说明该应用有更新可重新注入。 */
    public static boolean hasPendingUpdate(Context context, Container container, ModuleManager.Module module) {
        if (module == null || !module.isApp()) return false;
        String applied = getAppliedVersion(container, module.id);
        if (applied.isEmpty()) return false;
        String installed = ModuleManager.getInstalledVersion(context, module.id);
        return installed != null && !installed.isEmpty() && !applied.equals(installed);
    }

    public static int countPendingUpdates(Context context, Container container, Collection<String> selectedIds) {
        int count = 0;
        for (String id : selectedIds) {
            ModuleManager.Module module = ModuleManager.findModule(context, id);
            if (module != null && hasPendingUpdate(context, container, module)) count++;
        }
        return count;
    }

    // ---------- 路径工具 ----------

    /** 校验并规范化相对路径，拒绝绝对路径、盘符、上级目录和 Windows 非法字符。 */
    public static String sanitizeRelativePath(String rawPath) {
        if (rawPath == null) return null;
        String path = rawPath.trim().replace('\\', '/');
        if (path.isEmpty() || path.startsWith("/") || path.matches("^[A-Za-z]:.*")) return null;
        StringBuilder builder = new StringBuilder();
        for (String part : path.split("/")) {
            if (part.isEmpty() || part.equals(".")) continue;
            if (part.equals("..") || !isValidName(part)) return null;
            if (builder.length() > 0) builder.append('/');
            builder.append(part);
        }
        return builder.length() > 0 ? builder.toString() : null;
    }

    /** 把应用名等文本转成安全的单级文件夹名，非法字符替换为下划线。 */
    public static String sanitizeFolderName(String rawName) {
        if (rawName == null) return "";
        String name = rawName.trim();
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '/' || c == '\\' || c == ':' || c == '<' || c == '>' || c == '"' || c == '|' || c == '?' || c == '*' || c < 0x20) {
                builder.append('_');
            }
            else {
                builder.append(c);
            }
        }
        String result = builder.toString().trim();
        while (result.endsWith(".")) result = result.substring(0, result.length() - 1).trim();
        return result.equals(".") || result.equals("..") ? "" : result;
    }

    public static String sanitizeFileName(String rawName) {
        if (rawName == null) return "";
        String name = rawName.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) name = name.substring(slash + 1);
        String result = sanitizeFolderName(name);
        return result.equals(".") || result.equals("..") ? "" : result;
    }

    private static boolean isValidName(String name) {
        if (name.isEmpty() || name.equals(".") || name.equals("..")) return false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == ':' || c == '<' || c == '>' || c == '"' || c == '|' || c == '?' || c == '*' || c < 0x20) return false;
        }
        return true;
    }

    /** 绿色版目标目录（相对 drive_c）；未配置 installDir 时默认放到 Program Files/<应用名>。 */
    public static String resolveInstallDir(ModuleManager.Module module) {
        if (module == null) return null;
        if (module.installDir != null && !module.installDir.trim().isEmpty()) {
            return sanitizeRelativePath(module.installDir);
        }
        String folder = sanitizeFolderName(module.name);
        if (folder.isEmpty()) folder = sanitizeFolderName(module.id);
        if (folder.isEmpty()) return null;
        return "Program Files/" + folder;
    }

    /** 模块注入到容器内的目标路径（相对 drive_c）。 */
    public static String resolveTargetPath(ModuleManager.Module module) {
        if (module == null || !module.isApp()) return null;
        if (module.isInstaller()) {
            String fileName = sanitizeFileName(module.fileName);
            if (fileName.isEmpty()) return null;
            return sanitizeRelativePath("users/" + RootFS.USER + "/Desktop/" + fileName);
        }
        return resolveInstallDir(module);
    }

    private static File getDriveC(Container container) {
        return new File(container.getRootDir(), ".wine/drive_c");
    }

    private static boolean isInsideDriveC(Container container, File target) {
        try {
            File driveC = getDriveC(container).getCanonicalFile();
            File canonical = target.getCanonicalFile();
            String base = driveC.getPath();
            String path = canonical.getPath();
            return path.startsWith(base + File.separator) && !path.equals(base);
        }
        catch (IOException e) {
            return false;
        }
    }

    private static File targetFileFor(Container container, JSONObject record) {
        if (record == null) return null;
        String safeTarget = sanitizeRelativePath(record.optString("target", ""));
        if (safeTarget == null) return null;
        File target = new File(getDriveC(container), safeTarget);
        return isInsideDriveC(container, target) ? target : null;
    }

    private static boolean isTargetValid(ModuleManager.Module module, File target) {
        if (target == null) return false;
        if (module.isInstaller()) return target.isFile() && target.length() > 0;
        if (!target.isDirectory()) return false;
        if (module.unpack) {
            String[] children = target.list();
            return children != null && children.length > 0;
        }
        String fileName = sanitizeFileName(module.fileName);
        return !fileName.isEmpty() && new File(target, fileName).isFile();
    }

    // ---------- 注入 ----------

    private static void injectModule(Context context, Container container, ModuleManager.Module module, String targetPath, CopyStats stats) throws IOException {
        File target = new File(getDriveC(container), targetPath);
        if (!isInsideDriveC(container, target)) throw new IOException("内置路径超出容器范围");

        if (module.isInstaller()) {
            File source = ModuleManager.getModuleFile(context, module.id);
            if (source == null || !source.isFile()) throw new IOException("安装包文件不存在");
            File parent = target.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("无法创建安装包目录");
            linkOrCopyFile(source, target, stats);
            return;
        }

        if (module.unpack) {
            File contentDir = ModuleManager.getModuleContentDir(context, module.id);
            if (contentDir == null || !contentDir.isDirectory()) throw new IOException("模块内容目录不存在");
            if (target.exists() && !FileUtils.delete(target)) throw new IOException("无法清理旧版本目录");
            if (!target.mkdirs()) throw new IOException("无法创建内置目录");
            linkOrCopyTree(contentDir, target, stats);
        }
        else {
            File source = ModuleManager.getModuleFile(context, module.id);
            if (source == null || !source.isFile()) throw new IOException("模块文件不存在");
            if (target.exists() && !FileUtils.delete(target)) throw new IOException("无法清理旧版本目录");
            if (!target.mkdirs()) throw new IOException("无法创建内置目录");
            String fileName = sanitizeFileName(source.getName());
            if (fileName.isEmpty()) throw new IOException("模块文件名无效");
            linkOrCopyFile(source, new File(target, fileName), stats);
        }
    }

    private static void linkOrCopyTree(File sourceDir, File targetDir, CopyStats stats) throws IOException {
        File[] children = sourceDir.listFiles();
        if (children == null) throw new IOException("读取模块内容失败");
        for (File child : children) {
            if (FileUtils.isSymlink(child)) continue;
            File destination = new File(targetDir, child.getName());
            if (child.isDirectory()) {
                if (!destination.isDirectory() && !destination.mkdirs()) throw new IOException("无法创建目录 " + child.getName());
                linkOrCopyTree(child, destination, stats);
            }
            else if (child.isFile()) {
                linkOrCopyFile(child, destination, stats);
            }
        }
    }

    /** 同一文件系统下优先创建硬链接，失败（跨分区、不支持、权限限制）时回退为复制。 */
    private static void linkOrCopyFile(File source, File destination, CopyStats stats) throws IOException {
        File parent = destination.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("无法创建目录");
        if (destination.exists()) FileUtils.delete(destination);

        try {
            Files.createLink(destination.toPath(), source.toPath());
            stats.linkedFiles++;
            stats.linkedBytes += source.length();
            return;
        }
        catch (Exception ignored) {}

        if (!FileUtils.copy(source, destination) || !destination.isFile()) {
            FileUtils.delete(destination);
            throw new IOException("复制失败 " + source.getName());
        }
        stats.copiedFiles++;
        stats.copiedBytes += destination.length();
    }

    /**
     * 容器创建或启动时调用：只为尚未注入（或目标丢失）的已选应用执行注入。
     * 已有注入记录且目标有效的应用不会因为模块市场更新了版本而被自动覆盖，是否重新注入由用户在容器设置里决定。
     */
    public static ApplyResult applyPending(Context context, Container container) {
        ApplyResult result = new ApplyResult();
        if (context == null || container == null || container.getRootDir() == null) return result;
        Context appContext = context.getApplicationContext();
        ArrayList<String> selected = getSelectedIds(container);
        if (selected.isEmpty()) return result;

        JSONObject records = getRecords(container);
        boolean recordsChanged = false;

        for (String id : selected) {
            ModuleManager.Module module = ModuleManager.findModule(appContext, id);
            if (module == null || !module.isApp() || !ModuleManager.isInstalled(appContext, id)) {
                result.skipped++;
                result.skippedNames.add(module != null ? module.name : id);
                continue;
            }

            String installedVersion = ModuleManager.getInstalledVersion(appContext, id);
            if (installedVersion == null || installedVersion.isEmpty()) installedVersion = module.version;

            JSONObject record = records.optJSONObject(id);
            File existingTarget = targetFileFor(container, record);
            boolean existingValid = record != null && isTargetValid(module, existingTarget);
            if (existingValid) {
                result.upToDate++;
                continue;
            }

            String targetPath = resolveTargetPath(module);
            if (targetPath == null) {
                result.failed++;
                result.errors.add(module.name + ": 内置路径无效");
                continue;
            }

            CopyStats stats = new CopyStats();
            try {
                injectModule(appContext, container, module, targetPath, stats);
                stats.mergeInto(result);
                JSONObject newRecord = new JSONObject();
                newRecord.put("version", installedVersion);
                newRecord.put("target", targetPath);
                newRecord.put("installType", module.isInstaller() ? ModuleManager.INSTALL_TYPE_INSTALLER : ModuleManager.INSTALL_TYPE_PORTABLE);
                records.put(id, newRecord);
                result.applied++;
                recordsChanged = true;
            }
            catch (Exception e) {
                result.failed++;
                result.errors.add(module.name + ": " + errorMessage(e));
            }
        }

        if (recordsChanged) {
            container.putExtra(EXTRA_RECORDS, records.length() == 0 ? null : records.toString());
            container.saveData();
        }
        return result;
    }

    /**
     * 容器设置页保存时调用：应用选择变化，并按 reinjectUpdates 决定是否把已更新的应用重新注入到容器。
     */
    public static ApplyResult applySelection(Context context, Container container, Collection<String> newSelection, boolean reinjectUpdates) {
        ApplyResult result = new ApplyResult();
        if (context == null || container == null || container.getRootDir() == null) return result;
        Context appContext = context.getApplicationContext();

        LinkedHashSet<String> desired = new LinkedHashSet<>();
        if (newSelection != null) {
            for (String id : newSelection) {
                if (id != null && !id.trim().isEmpty()) desired.add(id.trim());
            }
        }

        JSONObject records = getRecords(container);
        boolean recordsChanged = false;

        ArrayList<String> oldSelected = getSelectedIds(container);
        LinkedHashSet<String> toRemove = new LinkedHashSet<>();
        for (String id : oldSelected) if (!desired.contains(id)) toRemove.add(id);
        for (Iterator<String> it = records.keys(); it.hasNext(); ) {
            String id = it.next();
            if (!desired.contains(id)) toRemove.add(id);
        }
        for (String id : toRemove) {
            JSONObject record = records.optJSONObject(id);
            if (record != null) {
                removeInjectedFiles(container, record);
                records.remove(id);
                recordsChanged = true;
                result.removed++;
            }
        }

        setSelectedIds(container, desired);

        for (String id : desired) {
            ModuleManager.Module module = ModuleManager.findModule(appContext, id);
            if (module == null || !module.isApp() || !ModuleManager.isInstalled(appContext, id)) {
                result.skipped++;
                result.skippedNames.add(module != null ? module.name : id);
                continue;
            }

            String installedVersion = ModuleManager.getInstalledVersion(appContext, id);
            if (installedVersion == null || installedVersion.isEmpty()) installedVersion = module.version;

            JSONObject record = records.optJSONObject(id);
            File existingTarget = targetFileFor(container, record);
            boolean existingValid = record != null && isTargetValid(module, existingTarget);
            boolean sameVersion = record != null && installedVersion.equals(record.optString("version", ""));
            if (existingValid && sameVersion) {
                result.upToDate++;
                continue;
            }
            if (existingValid && !reinjectUpdates) {
                result.upToDate++;
                continue;
            }

            String targetPath = resolveTargetPath(module);
            if (targetPath == null) {
                result.failed++;
                result.errors.add(module.name + ": 内置路径无效");
                continue;
            }

            CopyStats stats = new CopyStats();
            try {
                injectModule(appContext, container, module, targetPath, stats);
                stats.mergeInto(result);
                JSONObject newRecord = new JSONObject();
                newRecord.put("version", installedVersion);
                newRecord.put("target", targetPath);
                newRecord.put("installType", module.isInstaller() ? ModuleManager.INSTALL_TYPE_INSTALLER : ModuleManager.INSTALL_TYPE_PORTABLE);
                records.put(id, newRecord);
                recordsChanged = true;
                result.applied++;
            }
            catch (Exception e) {
                result.failed++;
                result.errors.add(module.name + ": " + errorMessage(e));
            }
        }

        if (recordsChanged) {
            container.putExtra(EXTRA_RECORDS, records.length() == 0 ? null : records.toString());
        }
        container.saveData();
        return result;
    }

    /**
     * 用户在容器设置里取消勾选时，删除由内置功能复制/链接进容器的文件。
     * 安装版只删除放入容器的安装包副本，不触碰已经安装的程序。
     */
    private static void removeInjectedFiles(Container container, JSONObject record) {
        File target = targetFileFor(container, record);
        if (target == null) return;
        String installType = record.optString("installType", ModuleManager.INSTALL_TYPE_PORTABLE);
        if (ModuleManager.INSTALL_TYPE_INSTALLER.equals(installType)) {
            if (target.isFile()) target.delete();
        }
        else {
            FileUtils.delete(target);
        }
    }

    /**
     * 模块市场卸载应用模块时调用：只解除所有容器里的自动内置关系并清掉注入记录，
     * 不删除容器内已经复制好的文件，避免误删用户数据；由用户进入容器自行清理。
     */
    public static int releaseModule(Context context, String moduleId) {
        if (context == null || moduleId == null || moduleId.isEmpty()) return 0;
        Context appContext = context.getApplicationContext();
        ContainerManager manager = new ContainerManager(appContext);
        int affected = 0;
        for (Container container : manager.getContainers()) {
            boolean changed = false;
            ArrayList<String> selected = getSelectedIds(container);
            if (selected.remove(moduleId)) {
                setSelectedIds(container, selected);
                changed = true;
            }
            JSONObject records = getRecords(container);
            if (records.has(moduleId)) {
                records.remove(moduleId);
                container.putExtra(EXTRA_RECORDS, records.length() == 0 ? null : records.toString());
                changed = true;
            }
            if (changed) {
                container.saveData();
                affected++;
            }
        }
        return affected;
    }

    public static int countContainersUsing(Context context, String moduleId) {
        if (context == null || moduleId == null || moduleId.isEmpty()) return 0;
        ContainerManager manager = new ContainerManager(context.getApplicationContext());
        int count = 0;
        for (Container container : manager.getContainers()) {
            if (getSelectedIds(container).contains(moduleId) || getRecords(container).has(moduleId)) count++;
        }
        return count;
    }

    /** 复制容器时同步内置应用的选择与注入记录，目标容器文件已随容器目录一起复制。 */
    public static void copyContainerExtras(Container source, Container destination) {
        if (source == null || destination == null) return;
        ArrayList<String> selected = getSelectedIds(source);
        if (!selected.isEmpty()) setSelectedIds(destination, selected);
        String records = source.getExtra(EXTRA_RECORDS, "");
        if (!records.isEmpty()) destination.putExtra(EXTRA_RECORDS, records);
    }

    private static String errorMessage(Exception e) {
        return e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
    }
}