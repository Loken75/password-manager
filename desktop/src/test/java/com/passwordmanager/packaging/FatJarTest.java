package com.passwordmanager.packaging;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Le JAR livré, seul. JSch y range ses classes Ed25519 et X25519 sous META-INF/versions : sans
 * « Multi-Release » dans le manifeste, elles sont ignorées, ce que les autres tests ne voient pas
 * puisqu'ils utilisent le JAR d'origine de JSch.
 */
class FatJarTest {

    @ParameterizedTest
    @ValueSource(strings = {"ED25519", "RSA"})
    void generatesSshKeys(String type) throws Exception {
        try (URLClassLoader packaged = open()) {
            Class<?> keys = packaged.loadClass("com.passwordmanager.sync.SshKeys");
            assertSame(packaged, keys.getClassLoader());
            Object entry = keys.getMethod("generate", String.class, String.class).invoke(null, "essai", type);
            assertEquals(type, entry.getClass().getMethod("getKeyType").invoke(entry));
        }
    }

    /** Échange de clés proposé en premier par OpenSSH. */
    @ParameterizedTest
    @ValueSource(strings = "com.jcraft.jsch.jce.XDH")
    void supportsX25519(String implementation) throws Exception {
        try (URLClassLoader packaged = open()) {
            Class<?> xdh = packaged.loadClass(implementation);
            var constructor = xdh.getDeclaredConstructor();
            constructor.setAccessible(true);
            var init = xdh.getMethod("init", String.class, int.class);
            init.setAccessible(true);
            init.invoke(constructor.newInstance(), "X25519", 32);
        }
    }

    private static URLClassLoader open() throws Exception {
        URL jar = Path.of(System.getProperty("fatJar")).toUri().toURL();
        return new URLClassLoader(new URL[] {jar}, ClassLoader.getPlatformClassLoader());
    }
}
