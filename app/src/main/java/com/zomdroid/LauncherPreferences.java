package com.zomdroid;

import static android.content.Context.MODE_PRIVATE;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;

import java.io.File;

public class LauncherPreferences {
    private static LauncherPreferences singleton;
    transient private SharedPreferences sharedPreferences;
    transient private Gson gson;

    private float renderScale = 1.f;
    private Renderer renderer = Renderer.GL4ES;
    private VulkanDriver vulkanDriver = VulkanDriver.SYSTEM_DEFAULT;
    private boolean isDebug = false;
    private AudioAPI audioAPI = AudioAPI.AAUDIO;
    private boolean deviceRendererMigrated = false;

    LauncherPreferences() {
        this.deviceRendererMigrated = true;
        if (isAdrenoDevice()) {
            this.renderer = Renderer.ZINK_ZFA;
            this.vulkanDriver = VulkanDriver.FREEDRENO;
        } else {
            // Mali/other non-Adreno GPUs: GL4ES is the supported path in Zomdroid.
            // Freedreno (ZINK_ZFA) is Adreno-only and crashes during texture loading on Mali.
            this.renderer = Renderer.GL4ES;
            this.vulkanDriver = VulkanDriver.SYSTEM_DEFAULT;
            this.renderScale = 0.6f;
        }
    }

    private static boolean isKgslSupported() {
        File kgsl = new File("/dev/kgsl-3d0");
        return kgsl.exists();
    }

    private static String sysProp(String key) {
        try {
            Class<?> clazz = Class.forName("android.os.SystemProperties");
            Object value = clazz.getMethod("get", String.class).invoke(null, key);
            return value == null ? "" : value.toString();
        } catch (Exception e) {
            return "";
        }
    }

    static boolean isAdrenoDevice() {
        if (!isKgslSupported()) {
            return false;
        }
        String sig = (sysProp("ro.soc.model") + " " + sysProp("ro.soc.manufacturer") + " "
                + sysProp("ro.hardware") + " " + Build.HARDWARE + " " + Build.BOARD + " " + Build.MANUFACTURER)
                .toLowerCase();
        return sig.contains("qualcomm") || sig.contains("adreno") || sig.contains("snapdragon")
                || sig.contains("qcom") || sig.contains("sm8") || sig.contains("sm7");
    }

    /**
     * One-time migration for preferences saved by older builds on non-Adreno devices.
     * Older defaults could select ZINK_ZFA + Freedreno on Mali GPUs, which force-closes
     * during texture loading. After this runs once, users may override manually.
     */
    private void migrateForDevice() {
        if (deviceRendererMigrated) {
            return;
        }
        boolean changed = false;
        if (!isAdrenoDevice()) {
            if (renderer == Renderer.ZINK_ZFA) {
                renderer = Renderer.GL4ES;
                changed = true;
            }
            if (vulkanDriver == VulkanDriver.FREEDRENO) {
                vulkanDriver = VulkanDriver.SYSTEM_DEFAULT;
                changed = true;
            }
            if (renderScale <= 0f || renderScale > 0.65f) {
                renderScale = 0.6f;
                changed = true;
            }
        }
        if (renderScale <= 0f) {
            renderScale = 0.6f;
            changed = true;
        }
        deviceRendererMigrated = true;
        changed = true;
        if (changed) {
            saveToPreferences();
        }
    }

    public static void init(@NonNull Context context) {
        SharedPreferences sharedPreferences = context.getSharedPreferences(C.shprefs.NAME, MODE_PRIVATE);
        String json = sharedPreferences.getString(C.shprefs.keys.LAUNCHER_PREFS, null);
        LauncherPreferences launcherPreferences;
        Gson gson = new Gson();
        if (json == null) {
            launcherPreferences = new LauncherPreferences();
        } else {
            launcherPreferences = gson.fromJson(json, LauncherPreferences.class);
        }
        launcherPreferences.sharedPreferences = sharedPreferences;
        launcherPreferences.gson = gson;
        singleton = launcherPreferences;
        launcherPreferences.migrateForDevice();
    }

    @Nullable
    public static LauncherPreferences getSingleton() {
        return singleton;
    }

    @NonNull
    public static LauncherPreferences requireSingleton() {
        if (singleton == null) {
            throw new RuntimeException("LauncherPreferences is not initialized");
        }
        return singleton;
    }

    public void saveToPreferences() {
        String json = gson.toJson(this);
        this.sharedPreferences
                .edit()
                .putString(C.shprefs.keys.LAUNCHER_PREFS, json)
                .apply();
    }

    public float getRenderScale() {
        return renderScale;
    }

    public void setRenderScale(float renderScale) {
        this.renderScale = Math.clamp(renderScale, 0.25f, 1.f);
        saveToPreferences();
    }

    public Renderer getRenderer() {
        return renderer;
    }

    public void setRenderer(Renderer renderer) {
        this.renderer = renderer;
        saveToPreferences();
    }

    public VulkanDriver getVulkanDriver() {
        return vulkanDriver;
    }

    public void setVulkanDriver(VulkanDriver vulkanDriver) {
        this.vulkanDriver = vulkanDriver;
        saveToPreferences();
    }

    public boolean isDebug() {
        return isDebug;
    }

    public void setDebug(boolean debug) {
        isDebug = debug;
        saveToPreferences();
    }

    public AudioAPI getAudioAPI() {
        return audioAPI;
    }

    public void setAudioAPI(AudioAPI audioAPI) {
        this.audioAPI = audioAPI;
        saveToPreferences();
    }

    public enum Renderer {
        ZINK_ZFA("libzfa.so"),
        ZINK_OSMESA("libOSMesa.so"),
        GL4ES("libgl4es.so");

        final String libName;

        Renderer(String libName) {
            this.libName = libName;
        }
    }

    public enum VulkanDriver {
        SYSTEM_DEFAULT(null),
        FREEDRENO("libvulkan_freedreno.so");

        final String libName;

        VulkanDriver(String libName) {
            this.libName = libName;
        }
    }

    public enum AudioAPI {
        AAUDIO,
        OPENSL
    }
}
