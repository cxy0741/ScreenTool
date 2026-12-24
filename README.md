# ScreenTool

HyperOS 截屏（`com.miui.screenshot`）编码调优的 LSPosed 模块。

**一句话**：把系统截屏默认的 JPEG 换成 PNG，拿到真正逐像素无损的截图；附带可选的广色域 ICC 与 16bit 容器输出。

当前版本 **v1.3**，适配 `com.miui.screenshot` `1.6.3.x`，已在 HyperOS 4.0.5（Android 17）上实测通过。

## 背景

HyperOS 自带截屏保存走 JPEG：

- `com.miui.screenshot.B#c2()` 构造保存任务时写死 `Bitmap.CompressFormat.JPEG`；
- 真正落盘的 `h1.g$a#j()` 里 quality 是 `0x64`（100）。

quality 100 不等于无损——JPEG 的 DCT 量化和色度抽样是算法级损失，截图里的文字、细线边缘一定会发糊、出彩色噪点。

本模块把这条链路改成 PNG：文件名模板同步变成 `Screenshot_%s_%s.png`，MediaStore 的 MIME 也一起对齐，不会出现“PNG 内容 + jpg 后缀”。

## 关于 16bit 色深（先看这段，别白折腾）

**拿不到真正的 16bit 数据。** 截图缓冲是 RGBA_8888：

- `W0/b#b()` 用 `ImageReader` 接 SurfaceFlinger 给的 HardwareBuffer，然后固定 `Bitmap.Config.ARGB_8888` + `copyPixelsFromBuffer`；
- 屏幕合成链路（SDR）本身也是每通道 8bit。

所以 `screen_encode_depth16` 只是把 8bit 值转成 `RGBA_F16` 再压 PNG，产出 16bit/通道的容器，**信息一点没多**，文件还大 2~3 倍。想要真 16bit，得从 SurfaceFlinger / HDR 截图接口那一层改，LSPosed 层做不到。

## 要求

- HyperOS / MIUI，系统应用 `com.miui.screenshot` 版本 `1.6.3.x`
- 已 root + LSPosed
- 目标 App 是平台签名的系统应用，改包重签会掉权限，所以只能走 hook

## 测试环境

本模块只在下面这一台机器上实测过，其它机型/系统版本的表现请自行验证：

| 项目 | 值 |
|---|---|
| 机型 | REDMI K80（认证型号 24117RK2CC） |
| SoC | 第三代骁龙 8，八核，最高 3.3 GHz |
| 内存 | 16 GB |
| 屏幕 | 3200 × 1440，6.67 英寸 |
| 电池 | 6550 mAh (typ) |
| 系统 | HyperOS 4.0.5.0.XOKCNXM.D02 |
| Android | 17（安全更新 2026-11-01） |
| 目标应用 | `com.miui.screenshot` `RELEASE-1.6.3.47-11051508`（versionCode `10603047`，minSdk 34 / targetSdk 36） |
| 框架 | LSPosed，作用域仅勾 `com.miui.screenshot` |
| 模块版本 | ScreenTool 1.3（versionCode 4） |

实测结果（3200 × 1440 全屏截图，`screen_encode_png=1`）：

| 画面 | 输出 | 体积 |
|---|---|---|
| 游戏结算画面（满屏胶片颗粒） | PNG，8bit RGB | 4.71 MB |
| 段位界面（大片平滑渐变） | PNG，8bit RGB | 1.57 MB |

两张的容积差只取决于画面复杂度，与质量无关——PNG 是无损的，不存在“压得小还一样清楚”。同样内容走 JPEG q100 大约 0.5 MB。

## 安装

自己编译出 `ScreenTool.apk`（仓库不提供已签名包，理由见“关于检测”），然后：

1. 安装 APK；
2. LSPosed 管理器 → 模块 → 启用「屏幕工具」；
3. 点开模块进入作用域：
   - **推荐应用**标签里直接就有「截屏」（模块内置了 `xposedscope` 声明）；
   - 没有的话切到 **所有应用** 标签 → 右上角菜单勾上 **显示系统应用** → 搜「截屏」或 `com.miui.screenshot`；
4. 勾上后 `su -c "am force-stop com.miui.screenshot"` 或重启手机。

> 覆盖安装后若作用域页还是老样子，是 LSPosed 管理器缓存，`su -c "am force-stop org.lsposed.manager"` 再打开。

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

开了日志就在 LSPosed 日志里搜 `scr`，正常应看到 `scr ready com.miui.screenshot`。

> 聊天工具里直接发原图会被客户端转码（实测 PNG 原件 4.71 MB 传到对方只剩 1.2 MB 的有损 WebP），要看真实格式就把文件打 zip 再发，或者直接报文件名后缀 + 体积。

## 实现

| Hook | 目标 | 作用 |
|---|---|---|
| 1 | `android.graphics.Bitmap#compress(CompressFormat,int,OutputStream)` | 兜底：把非 PNG 的输出改 PNG、quality 100；可选先 `copy(RGBA_F16)` |
| 2 | `com.miui.screenshot.b0` 所有含 `CompressFormat` 参数的构造器 | 格式换 PNG，`e0` 的文件名模板与 MIME 随之对齐 |
| 3 | `core.util.widecolor.DisplayEnvironmentReader#readWideColorSettingEnabled`（private） | 可选：强制宽色域判定通过，保存时带 DCI-P3 / BT2020 的 iCCP |

`b0` 是保存数据对象（字段 `b`=Bitmap、`e`=CompressFormat），`e0`（`AsyncTask`）负责取名和写盘，落盘在 `h1.g$a#j()`：JPEG 分支先写 EXIF + ICC 再 compress，PNG 分支直接 compress。因此只改格式不需要碰写盘逻辑。

所有类名用 `findClassIfExists` + 遍历构造器/方法获取，版本不匹配时静默跳过，不会崩。

## 目录

```
├── AndroidManifest.xml           # 中性包名 com.screen.encode，只留必需 meta-data
├── assets/xposed_init            # LSPosed 入口：com.screen.encode.Init
├── assets/xposedscope            # 推荐作用域（纯文本写法）
├── res/values/arrays.xml         # 推荐作用域（string-array 写法）
├── src/com/screen/encode/Init.java
├── stubs/                        # Xposed API 编译期桩，打包前剔除
└── build.sh                      # aapt2 + javac + d8 + zipalign + apksigner
```

## 编译

无 Gradle，纯命令行：

```bash
export ANDROID_SDK=/path/to/android-sdk          # 需要 build-tools;34.0.0 与 platforms;android-34
export JAVA_HOME=/path/to/jdk17
bash build.sh
```

产物 `ScreenTool.apk`。首次编译会自动生成 `keystore.jks`（中性 DN），**请用你自己的签名**替换。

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

`xposedscope` 会额外多一行目标包名，但它只暴露本模块就是给截屏用的，不影响其它检测面。

本项目已尽量收敛：无权限、无组件、不落文件、默认不打日志、键名与签名中性化。真要挡住“枚举已安装应用 + 扫 dex 特征”的检测，请配合 HMA 之类的应用列表隐藏工具，并把本模块从所有非目标应用的作用域里拿掉。

## 更新记录

- **v1.3** — 作用域声明双写（`assets/xposedscope` + `res/values/arrays.xml`），兼容只认 meta-data 写法的 LSPosed 版本；构建脚本支持资源编译；README 补安装与验证流程；补实测环境（REDMI K80 / HyperOS 4.0.5 / Android 17）
- **v1.2** — 新增 `assets/xposedscope`，作用域页“推荐应用”可直接列出截屏
- **v1.1** — 隐藏性加固：包名 `com.screen.encode`、入口类 `Init`、日志默认关闭、设置键中性化、中性签名 DN、dex 去调试信息、精简 meta-data，并对成品 APK 做指纹体检
- **v1.0** — 首版：PNG 无损 + 可选 RGBA_F16 / 广色域

## License

MIT
