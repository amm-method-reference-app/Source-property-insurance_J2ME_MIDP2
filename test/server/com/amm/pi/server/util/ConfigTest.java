package com.amm.pi.server.util;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import junit.framework.TestCase;

public class ConfigTest extends TestCase {

    private File base() {
        File d = new File(System.getProperty("pi.test.tmp", "build/testdata"), "cfg" + System.nanoTime()).getAbsoluteFile();
        d.mkdirs();
        return d;
    }

    private File props(File dir, String name, String text) throws Exception {
        File f = new File(dir, name);
        OutputStream o = new FileOutputStream(f);
        o.write(text.getBytes("UTF-8"));
        o.close();
        return f;
    }

    public void testFileValuesAndTypedGetters() throws Exception {
        File d = base();
        File f = props(d, "a.properties", "alpha=one\nn=42\nbig=9000000000\nflag=true\nbad=xx\n");
        Config c = Config.load(d, new File[] {f});
        assertEquals("one", c.get("alpha", "d"));
        assertEquals("d", c.get("missing", "d"));
        assertEquals(42, c.getInt("n", 0));
        assertEquals(7, c.getInt("bad", 7));
        assertEquals(9000000000L, c.getLong("big", 0L));
        assertTrue(c.getBool("flag", false));
        assertFalse(c.getBool("missing", false));
    }

    public void testLaterFileOverridesEarlier() throws Exception {
        File d = base();
        File a = props(d, "a.properties", "k=first\nonly.a=1\n");
        File b = props(d, "b.properties", "k=second\n");
        Config c = Config.load(d, new File[] {a, b, new File(d, "absent.properties")});
        assertEquals("second", c.get("k", ""));
        assertEquals("1", c.get("only.a", ""));
    }

    public void testSystemPropertyBeatsFile() throws Exception {
        File d = base();
        File a = props(d, "a.properties", "pi.test.override=file\n".replace("pi.test.override", "test.override"));
        Config c = Config.load(d, new File[] {a});
        assertEquals("file", c.get("test.override", ""));
        System.setProperty("pi.test.override", "sysprop");
        try {
            assertEquals("sysprop", c.get("test.override", ""));
        } finally {
            System.clearProperty("pi.test.override");
        }
        assertEquals("file", c.get("test.override", ""));
    }

    public void testSetAndPathResolution() throws Exception {
        File d = base();
        Config c = Config.defaults(d).set("x.dir", "sub/dir");
        assertEquals(new File(d, "sub/dir").getPath(), c.path("x.dir", "ignored").getPath());
        assertEquals(new File(d, "fallback").getPath(), c.path("nothing", "fallback").getPath());
        File abs = new File(d, "elsewhere").getAbsoluteFile();
        assertEquals(abs.getPath(), c.set("y.dir", abs.getPath()).path("y.dir", "z").getPath());
    }
}
