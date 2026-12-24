package de.robv.android.xposed;

/**
 * 编译期桩。
 */
public interface IXposedHookLoadPackage {

    void handleLoadPackage(de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam lpparam)
            throws Throwable;
}
