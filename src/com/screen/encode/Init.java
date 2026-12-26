package com.screen.encode;

import android.app.Application;
import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.provider.Settings;

import java.io.OutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * HyperOS 截屏编码调优（仅作用于 com.miui.screenshot）
 *
 * 开关用系统设置项，键名做了中性化处理（不带模块/作者特征），
 * 默认静默（不打日志），需要排障时才打开 screen_encode_log。
 */
public class Init implements IXposedHookLoadPackage {

    private static final String PKG = "com.miui.screenshot";

    private static final String K_PNG = "screen_encode_png";
    private static final String K_ALL = "screen_encode_png_all";
    private static final String K_16 = "screen_encode_depth16";
    private static final String K_WIDE = "screen_encode_wide";
    private static final String K_LOG = "screen_encode_log";

    private static volatile boolean fPng = true;
    private static volatile boolean fAll = false;
    private static volatile boolean f16 = false;
    private static volatile boolean fWide = false;
    private static volatile boolean fLog = false;

    private static Context ctx;
    private static long stamp = 0L;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (!PKG.equals(lp.packageName)) {
            return;
        }
        try {
            hookCtx();
            hookCompress();
            hookFormat(lp);
            hookEditorPng(lp);
            hookWide(lp);
            info("ready " + lp.processName);
        } catch (Throwable t) {
            info("init " + t);
        }
    }

    private void hookCtx() {
        XposedHelpers.findAndHookMethod(Application.class, "attach", Context.class,
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam p) {
                        ctx = (Context) p.args[0];
                        reload(true);
                    }
                });
    }

    private static void reload(boolean force) {
        Context c = ctx;
        if (c == null) {
            return;
        }
        long now = System.currentTimeMillis();
        if (!force && now - stamp < 1500L) {
            return;
        }
        stamp = now;
        ContentResolver cr = c.getContentResolver();
        fPng = get(cr, K_PNG, 1) != 0;
        fAll = get(cr, K_ALL, 0) != 0;
        f16 = get(cr, K_16, 0) != 0;
        fWide = get(cr, K_WIDE, 0) != 0;
        fLog = get(cr, K_LOG, 0) != 0;
    }

    private static int get(ContentResolver cr, String k, int d) {
        try {
            return Settings.System.getInt(cr, k, d);
        } catch (Throwable t) {
            return d;
        }
    }

    private void hookCompress() {
        XposedHelpers.findAndHookMethod(Bitmap.class, "compress",
                Bitmap.CompressFormat.class, int.class, OutputStream.class,
                new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam p) {
                        reload(false);
                        if (!fPng) {
                            return;
                        }
                        // 只在“本来就是 PNG”时动手：JPEG 那条路下游挂着 EXIF/ICC 专用流，
                        // 在这一层把格式换掉会写出坏文件（编辑/裁切/长截图保存失败就是这么来的）。
                        Bitmap.CompressFormat fmt = (Bitmap.CompressFormat) p.args[0];
                        if (fmt != Bitmap.CompressFormat.PNG) {
                            return;
                        }
                        p.args[1] = 100;
                        if (!f16) {
                            return;
                        }
                        Bitmap src = (Bitmap) p.thisObject;
                        if (src == null || src.isRecycled()
                                || src.getConfig() == Bitmap.Config.RGBA_F16) {
                            return;
                        }
                        try {
                            Bitmap w = src.copy(Bitmap.Config.RGBA_F16, false);
                            if (w == null) {
                                return;
                            }
                            boolean ok = w.compress(Bitmap.CompressFormat.PNG, 100,
                                    (OutputStream) p.args[2]);
                            w.recycle();
                            p.setResult(ok);
                        } catch (Throwable t) {
                            info("f16 " + t);
                        }
                    }
                });
    }

    private void hookFormat(XC_LoadPackage.LoadPackageParam lp) {
        Class<?> c = XposedHelpers.findClassIfExists("com.miui.screenshot.b0", lp.classLoader);
        if (c == null) {
            return;
        }
        for (Constructor<?> ct : c.getDeclaredConstructors()) {
            Class<?>[] pts = ct.getParameterTypes();
            final int idx = find(pts);
            if (idx < 0) {
                continue;
            }
            XposedBridge.hookMethod(ct, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    reload(false);
                    if (fPng) {
                        p.args[idx] = Bitmap.CompressFormat.PNG;
                    }
                }
            });
        }
    }

    private static int find(Class<?>[] arr) {
        for (int i = 0; i < arr.length; i++) {
            if (arr[i] == Bitmap.CompressFormat.class) {
                return i;
            }
        }
        return -1;
    }

    /**
     * 编辑/裁切/长截图的保存走相册编辑器那套，格式由 isSavedAsPng() 决定。
     * 从源头判成 PNG，文件名、MIME、编码三处才会一致；
     * 只在 Bitmap#compress 层硬改格式会写出“PNG 内容 + jpg 壳”，保存直接失败。
     */
    private void hookEditorPng(XC_LoadPackage.LoadPackageParam lp) {
        String[] names = {
                "com.miui.gallery.editor.photo.app.DraftManager",
                "com.miui.gallery.editor.photo.scribbles.ScreenImageManager",
        };
        for (String n : names) {
            Class<?> c = XposedHelpers.findClassIfExists(n, lp.classLoader);
            if (c == null) {
                continue;
            }
            Method m;
            try {
                m = c.getDeclaredMethod("isSavedAsPng");
            } catch (Throwable t) {
                continue;
            }
            if (m.getReturnType() != boolean.class) {
                continue;
            }
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    reload(false);
                    if (fPng && fAll) {
                        p.setResult(Boolean.TRUE);
                    }
                }
            });
        }
    }

    private void hookWide(XC_LoadPackage.LoadPackageParam lp) {
        Class<?> c = XposedHelpers.findClassIfExists(
                "com.miui.screenshot.core.util.widecolor.DisplayEnvironmentReader",
                lp.classLoader);
        if (c == null) {
            return;
        }
        for (Method m : c.getDeclaredMethods()) {
            if (!"readWideColorSettingEnabled".equals(m.getName())
                    || m.getReturnType() != boolean.class) {
                continue;
            }
            m.setAccessible(true);
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    reload(false);
                    if (fWide) {
                        p.setResult(Boolean.TRUE);
                    }
                }
            });
        }
    }

    private static void info(String s) {
        if (fLog) {
            XposedBridge.log("scr " + s);
        }
    }
}
