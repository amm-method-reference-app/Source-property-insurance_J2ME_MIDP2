package com.amm.pi.server.util;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * Externalised settings. Values come from config/server.properties, optionally
 * overlaid by config/db.local.properties (generated, never committed) and by
 * system properties prefixed "pi." (for example -Dpi.server.port=9000).
 */
public final class Config {
    private final Properties p = new Properties();
    private final File baseDir;

    public Config(File baseDir) {
        this.baseDir = baseDir;
    }

    public static Config load(File baseDir, File[] files) throws IOException {
        Config c = new Config(baseDir);
        for (int i = 0; i < files.length; i++) {
            if (files[i].isFile()) {
                InputStream in = new FileInputStream(files[i]);
                try {
                    c.p.load(in);
                } finally {
                    in.close();
                }
            }
        }
        return c;
    }

    public static Config defaults(File baseDir) {
        return new Config(baseDir);
    }

    public Config set(String key, String value) {
        p.setProperty(key, value);
        return this;
    }

    public String get(String key, String def) {
        String sys = System.getProperty("pi." + key);
        if (sys != null) {
            return sys;
        }
        String env = System.getenv("PI_" + key.toUpperCase().replace('.', '_'));
        if (env != null && env.length() > 0) {
            return env;
        }
        return p.getProperty(key, def);
    }

    public int getInt(String key, int def) {
        try {
            return Integer.parseInt(get(key, Integer.toString(def)).trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    public long getLong(String key, long def) {
        try {
            return Long.parseLong(get(key, Long.toString(def)).trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    public boolean getBool(String key, boolean def) {
        return "true".equalsIgnoreCase(get(key, def ? "true" : "false").trim());
    }

    public File getBaseDir() {
        return baseDir;
    }

    /** Resolves a configured path relative to the project base directory. */
    public File path(String key, String def) {
        File f = new File(get(key, def));
        return f.isAbsolute() ? f : new File(baseDir, f.getPath());
    }
}
