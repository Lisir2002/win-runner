package com.winlator.xserver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TextInputMappingTest {
    @Test
    public void asciiAndLatin1UseDirectKeysyms() {
        assertEquals('a', TextInputMapping.keysymForCodePoint('a'));
        assertEquals('Z', TextInputMapping.keysymForCodePoint('Z'));
        assertEquals('1', TextInputMapping.keysymForCodePoint('1'));
        assertEquals(0xE9, TextInputMapping.keysymForCodePoint(0xE9));
        assertTrue(TextInputMapping.isPrintableAscii('a'));
        assertFalse(TextInputMapping.isPrintableAscii(0x4E2D));
    }

    @Test
    public void cjkUsesUnicodeKeysymOffset() {
        int keysym = TextInputMapping.keysymForCodePoint('中');
        assertEquals(0x01000000 | 0x4E2D, keysym);
        assertTrue(TextInputMapping.isUnicodeDirectKeysym(keysym));
        assertEquals(0x01000000 | 0xFFFD, TextInputMapping.keysymForCodePoint(0xFFFD));
    }

    @Test
    public void controlAndSupplementaryMappings() {
        assertEquals(0, TextInputMapping.keysymForCodePoint('\n'));
        assertEquals(0, TextInputMapping.keysymForCodePoint('\t'));
        assertEquals(0, TextInputMapping.keysymForCodePoint(0x1F600));
    }
}
