package com.winlator.display;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DisplayModelsTest {
    @Test
    public void displayModeParsesPersistedValuesAndFallsBackToDesktop() {
        assertEquals(DisplayMode.DESKTOP, DisplayMode.parse("desktop"));
        assertEquals(DisplayMode.MOBILE, DisplayMode.parse("MOBILE"));
        assertEquals(DisplayMode.DESKTOP, DisplayMode.parse(""));
        assertEquals(DisplayMode.DESKTOP, DisplayMode.parse(null));
    }

    @Test
    public void descriptorMatchesWineWindowClassName() {
        AppDescriptor notepad = new AppDescriptor("system:notepad", "Notepad", AppDescriptor.Kind.SYSTEM,
                AppDescriptor.Presentation.WINE_WINDOW, 0, "C:\\windows\\notepad.exe", "", "notepad.exe", null, "");
        assertTrue(notepad.matchesClassName("notepad.exe"));
        assertTrue(notepad.matchesClassName("notepad"));
        assertFalse(notepad.matchesClassName("winecfg.exe"));
        assertEquals("notepad.exe", notepad.getExecutableName());
        assertTrue(notepad.usableInWine());
    }

    @Test
    public void nativePresentationFallsBackWhenPageMissing() {
        AppDescriptor nativeApp = new AppDescriptor("system:files", "Files", AppDescriptor.Kind.SYSTEM,
                AppDescriptor.Presentation.NATIVE, 0, "C:\\windows\\wfm.exe", "", "", "not_registered_page", "");
        assertEquals(AppDescriptor.Presentation.WINE_WINDOW, nativeApp.effectivePresentation());
        assertFalse(nativeApp.usesNativePage());
        assertFalse(nativeApp.usableInWine());

        AppDescriptor registered = new AppDescriptor("system:files", "Files", AppDescriptor.Kind.SYSTEM,
                AppDescriptor.Presentation.NATIVE, 0, "C:\\windows\\wfm.exe", "", "", NativeAppRegistry.PAGE_CONTAINER_FILES, "");
        assertEquals(AppDescriptor.Presentation.NATIVE, registered.effectivePresentation());
        assertTrue(registered.usesNativePage());
    }

    @Test
    public void taskTracksWindowsAndState() {
        AppDescriptor app = new AppDescriptor("system:notepad", "Notepad", AppDescriptor.Kind.SYSTEM,
                AppDescriptor.Presentation.WINE_WINDOW, 0, "C:\\windows\\notepad.exe", "", "", null, "");
        AppTask task = new AppTask("wine:system:notepad", app, AppDescriptor.Presentation.WINE_WINDOW);
        assertEquals(AppTask.State.STARTING, task.state);
        assertFalse(task.hasWindows());
        task.addWindow(11, true);
        task.addWindow(12, false);
        assertEquals(AppTask.State.RUNNING, task.state);
        assertTrue(task.hasWindows());
        assertTrue(task.containsTopLevelWindow(11));
        assertFalse(task.containsTopLevelWindow(12));
        assertTrue(task.containsWindow(12));
        assertEquals(11, task.getPrimaryWindowId());
        task.removeWindow(11);
        assertFalse(task.hasWindows());
        assertFalse(task.containsWindow(11));
    }
}
