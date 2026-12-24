package de.robv.android.xposed;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * 编译期桩。
 */
public final class XposedHelpers {

    private XposedHelpers() {
    }

    public static Class<?> findClass(String className, ClassLoader classLoader) {
        throw new RuntimeException("stub");
    }

    public static Class<?> findClassIfExists(String className, ClassLoader classLoader) {
        throw new RuntimeException("stub");
    }

    public static Method findMethodExact(Class<?> clazz, String methodName, Object... parameterTypes) {
        throw new RuntimeException("stub");
    }

    public static Method findMethodExactIfExists(Class<?> clazz, String methodName, Object... parameterTypes) {
        throw new RuntimeException("stub");
    }

    public static Constructor<?> findConstructorExact(Class<?> clazz, Object... parameterTypes) {
        throw new RuntimeException("stub");
    }

    public static XC_MethodHook.Unhook findAndHookMethod(Class<?> clazz, String methodName,
                                                         Object... parameterTypesAndCallback) {
        throw new RuntimeException("stub");
    }

    public static XC_MethodHook.Unhook findAndHookMethod(String className, ClassLoader classLoader,
                                                         String methodName,
                                                         Object... parameterTypesAndCallback) {
        throw new RuntimeException("stub");
    }

    public static Object getObjectField(Object obj, String fieldName) {
        throw new RuntimeException("stub");
    }

    public static int getIntField(Object obj, String fieldName) {
        throw new RuntimeException("stub");
    }
}
