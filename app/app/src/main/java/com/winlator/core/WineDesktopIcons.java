package com.winlator.core;

import android.content.Context;

import com.winlator.container.Container;
import com.winlator.win32.MSLink;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;

/** 为 Wine 虚拟桌面预置系统图标与内置应用快捷方式（.lnk）。 */
public abstract class WineDesktopIcons {
    private static final String VERSION = "1";

    public static boolean create(Context context, Container container) {
        if (VERSION.equals(container.getExtra("desktopIconsVersion"))) return false;

        File desktopDir = new File(container.getUserDir(), "Desktop");
        if (!desktopDir.isDirectory() && !desktopDir.mkdirs()) return false;

        try {
            JSONArray data = new JSONArray(FileUtils.readString(context, "wine_desktop_icons.json"));
            for (int i = 0; i < data.length(); i++) {
                JSONObject item = data.getJSONObject(i);
                File outputFile = new File(desktopDir, item.getString("name")+".lnk");
                if (outputFile.exists()) continue;

                MSLink.LinkInfo linkInfo = new MSLink.LinkInfo();
                linkInfo.targetPath = item.getString("path");
                linkInfo.arguments = item.optString("arguments");
                linkInfo.iconLocation = item.optString("iconLocation", linkInfo.targetPath);
                linkInfo.iconIndex = item.optInt("iconIndex", 0);
                MSLink.createFile(linkInfo, outputFile);
            }
        }
        catch (JSONException e) {
            return false;
        }

        container.putExtra("desktopIconsVersion", VERSION);
        return true;
    }
}