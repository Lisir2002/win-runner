package com.winlator.core;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class BuiltinAppPathTest {
    @Test
    public void relativePathKeepsNormalSegments() {
        assertEquals("Program Files/My App", BuiltinAppManager.sanitizeRelativePath("Program Files/My App"));
        assertEquals("Program Files/My App", BuiltinAppManager.sanitizeRelativePath("Program Files\\My App"));
        assertEquals("Program Files/My App", BuiltinAppManager.sanitizeRelativePath("  Program Files//./My App  "));
    }

    @Test
    public void relativePathRejectsEscapesAndInvalidNames() {
        assertNull(BuiltinAppManager.sanitizeRelativePath(""));
        assertNull(BuiltinAppManager.sanitizeRelativePath("../outside"));
        assertNull(BuiltinAppManager.sanitizeRelativePath("Program Files/../../outside"));
        assertNull(BuiltinAppManager.sanitizeRelativePath("/absolute/path"));
        assertNull(BuiltinAppManager.sanitizeRelativePath("C:/Windows"));
        assertNull(BuiltinAppManager.sanitizeRelativePath("Program Files/a:b"));
        assertNull(BuiltinAppManager.sanitizeRelativePath("Program Files/bad|name"));
    }

    @Test
    public void folderNameReplacesInvalidCharacters() {
        assertEquals("My_App_", BuiltinAppManager.sanitizeFolderName("My:App?"));
        assertEquals("NotePad", BuiltinAppManager.sanitizeFolderName("NotePad..."));
        assertEquals("", BuiltinAppManager.sanitizeFolderName(".."));
        assertEquals("demo.exe", BuiltinAppManager.sanitizeFileName("C:\\Temp\\demo.exe"));
    }

    @Test
    public void idsAreTrimmedDedupedAndJoined() {
        ArrayList<String> ids = BuiltinAppManager.parseIds(" app-a, app-b ,app-a,, ");
        assertEquals(Arrays.asList("app-a", "app-b"), ids);
        assertEquals("app-a,app-b", BuiltinAppManager.joinIds(ids));
        assertEquals("", BuiltinAppManager.joinIds(new ArrayList<>()));
    }
}