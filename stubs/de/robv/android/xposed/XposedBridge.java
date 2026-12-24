package de.robv.android.xposed;

import java.lang.reflect.Member;

/**
 * 编译期桩：仅用于 javac 通过，构建时会从 dex 中剔除。
 */
public final class XposedBridge {

    private XposedBridge() {
    }

    public static void log(String text) {
        throw new RuntimeException("stub");
    }

    public static void log(Throwable t) {
        throw new RuntimeException("stub");
    }

    public static XC_MethodHook.Unhook hookMethod(Member hookMethod, XC_MethodHook callback) {
        throw new RuntimeException("stub");
    }
}
