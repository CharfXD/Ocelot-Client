package dev.ocelot.launcher;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MinecraftInstallerTest {
    @Test
    void selectsNativeLibrariesForTheCurrentPlatform() {
        assertTrue(MinecraftInstaller.nativeClassifierMatches(
                "org.lwjgl:lwjgl:3.4.1:natives-linux", "linux", "amd64"));
        assertFalse(MinecraftInstaller.nativeClassifierMatches(
                "org.lwjgl:lwjgl:3.4.1:natives-windows", "linux", "amd64"));
        assertFalse(MinecraftInstaller.nativeClassifierMatches(
                "org.lwjgl:lwjgl:3.4.1:natives-linux", "linux", "aarch64"));
    }

    @Test
    void selectsArchitectureSpecificMacAndWindowsNatives() {
        assertTrue(MinecraftInstaller.nativeClassifierMatches(
                "org.lwjgl:lwjgl:3.4.1:natives-macos-arm64", "osx", "aarch64"));
        assertFalse(MinecraftInstaller.nativeClassifierMatches(
                "org.lwjgl:lwjgl:3.4.1:natives-macos", "osx", "aarch64"));
        assertTrue(MinecraftInstaller.nativeClassifierMatches(
                "org.lwjgl:lwjgl:3.4.1:natives-windows-x86", "windows", "x86"));
    }

    @Test
    void keepsOrdinaryLibrariesOnClasspathForEveryPlatform() {
        assertTrue(MinecraftInstaller.nativeClassifierMatches(
                "org.lwjgl:lwjgl:3.4.1", "linux", "amd64"));
    }
}
