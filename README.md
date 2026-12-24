# ScreenTool

HyperOS 截屏（`com.miui.screenshot`）编码调优的 LSPosed 模块。

**一句话**：把系统截屏默认的 JPEG 换成 PNG，拿到真正逐像素无损的截图；附带可选的广色域 ICC 与 16bit 容器输出。

## 背景

HyperOS 自带截屏保存走 JPEG：

- `com.miui.screenshot.B#c2()` 构造保存任务时写死 `Bitmap.CompressFormat.JPEG`；
- 真正落盘的 `h1.g$a#j()` 里 quality 是 `0x64`（100）。

quality 100 不等于无损——JPEG 的 DCT 量化和色度抽样是算法级的损失，截图里的文字、细线边缘一定会发糊、出彩色噪点。

本模块把这条链路改成 PNG：文件名模板同步变成 `Screenshot_%s_%s.png`，MediaStore 的 MIME 也一起对齐，不会出现“PNG 内容 + jpg 后缀”。

## 关于 16bit 色深（先看这段，别白折腾）

**拿不到真正的 16bit 数据。** 截图缓冲是 RGBA_8888：

- `W0/b#b()` 用 `ImageReader` 接 SurfaceFlinger 给的 HardwareBuffer，然后固定 `Bitmap.Config.ARGB_8888` + `copyPixelsFromBuffer`；
- 屏幕合成链路（SDR）本身也是每通道 8bit。

所以 `screen_encode_depth16` 只是把 8bit 值转成 `RGBA_F16` 再压 PNG，产出 16bit/通道的容器，**信息一点没多**，文件还大 2~3 倍。想要真 16bit，得从 SurfaceFlinger / HDR 截图接口那一层改，LSPosed 层做不到。

## 要求

- HyperOS / MIUI，系统应用 `com.miui.screenshot` 版本 `1.6.3.x`（本文按 `RELEASE-1.6.3.47-11051508` 分析）
- 已 root + LSPosed
- 目标 App 是平台签名的系统应用，改包重签会掉权限，所以只能走 hook

## 安装

1. 安装自行编译出的 `ScreenTool.apk`；
2. LSPosed 管理器 → 模块 → 启用「屏幕工具」；
3. 作用域只勾 **截屏 / com.miui.screenshot**（在“显示系统应用”里）；
4. `su -c "am force-stop com.miui.screenshot"` 或重启手机。

> 作用域只留这一个系统应用，模块不会被注入到任何第三方 App，运行期对其它应用零存在感。

## 开关

全部走系统设置项，改完 1.5 秒内生效，不用重启：

```bash
su -c "settings put system screen_encode_png 1"       # 1=PNG 无损（默认） 0=还原 JPEG
su -c "settings put system screen_encode_png_all 1"   # 导出/分享等其它路径也转 PNG（默认 0）
su -c "settings put system screen_encode_depth16 1"   # 16bit 容器（默认 0，无信息增益）
su -c "settings put system screen_encode_wide 1"      # 强制广色域 ICC（默认 0）
su -c "settings put system screen_encode_log 1"       # 输出 LSPosed 日志（默认 0，静默）
```

验证：

```bash
su -c "ls -t /sdcard/Pictures/Screenshots/*.png | head -1"
su -c "xxd -s 24 -l 1 <上面的文件>"   # 08 = 8bit/通道，10 = 16bit/通道
```

## 实现

| Hook | 目标 | 作用 |
|---|---|---|
| 1 | `android.graphics.Bitmap#compress(CompressFormat,int,OutputStream)` | 兜底：把非 PNG 的输出改 PNG、quality 100；可选先 `copy(RGBA_F16)` |
| 2 | `com.miui.screenshot.b0` 所有含 `CompressFormat` 参数的构造器 | 格式换 PNG，`e0` 的文件名模板与 MIME 随之对齐 |
| 3 | `core.util.widecolor.DisplayEnvironmentReader#readWideColorSettingEnabled`（private） | 可选：强制宽色域判定通过，保存时带 DCI-P3 / BT2020 的 iCCP |

`b0` 是保存数据对象（字段 `b`=Bitmap、`e`=CompressFormat），`e0`（`AsyncTask`）负责取名和写盘，落盘在 `h1.g$a#j()`：JPEG 分支会先写 EXIF + ICC 再 compress，PNG 分支直接 compress。因此只改格式不需要碰写盘逻辑。

所有类名都用 `findClassIfExists` + 遍历构造器/方法的方式获取，版本不匹配时静默跳过，不会崩。

## 编译

无 Gradle，纯命令行（aapt2 + javac + d8 + zipalign + apksigner）：

```bash
export ANDROID_SDK=/path/to/android-sdk          # 需要 build-tools;34.0.0 与 platforms;android-34
export JAVA_HOME=/path/to/jdk17
bash build.sh
```

产物 `ScreenTool.apk`。首次编译会自动生成 `keystore.jks`（中性 DN），**请用你自己的签名**替换。

`stubs/` 下是 Xposed API 的编译期桩，打包前由脚本剔除，不会进 dex。

## 已知边界

- `b0`、`W0`、`h1` 均为混淆名，HyperOS 升级截屏版本后可能变化，需要按新 smali 更新；改名前模块不会崩，只是不生效。
- 长截图本来就是 PNG（`LongScreenshotActivity$10`），不受影响。
- 开启 `screen_encode_png_all` 后，分享/导出路径可能出现“文件名 .webp、内容 PNG”，安卓靠内容嗅探一般能读，个别三方 App 会犯傻，默认关闭。
- 不动分辨率、DPI、EXIF，只改编码格式与色彩描述。

## 关于检测

模块必然保留三处指纹，任何 Xposed 模块都躲不掉：

1. `assets/xposed_init`（LSPosed 的入口声明）
2. `<meta-data android:name="xposedmodule">`（LSPosed 靠它识别模块）
3. dex 中对 `de.robv.android.xposed.*` 的类型引用（入口类必须实现 `IXposedHookLoadPackage`）

本项目已尽量收敛：无权限、无组件、不落文件、默认不打日志、键名与签名中性化。真要挡住“枚举已安装应用 + 扫 dex 特征”的检测，请配合 HMA 之类的应用列表隐藏工具，并把本模块从所有非目标应用的作用域里拿掉。

## License

MIT
