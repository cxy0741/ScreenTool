# ScreenTool

HyperOS 截屏（`com.miui.screenshot`）编码调优的 LSPosed 模块。

**一句话**：把系统截屏默认的 JPEG 换成 PNG，拿到真正逐像素无损的截图；附带可选的广色域 ICC 与 16bit 容器输出。

当前版本 **v1.4**，适配 `com.miui.screenshot` `1.6.3.x`（本文按 `RELEASE-1.6.3.47-11051508` 分析）。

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

- 机型：REDMI K80
- 系统：HyperOS 4.0.5.0.XOKCNXM.D02（Android 17，安全更新 2026-11-01）
- 目标应用：`com.miui.screenshot` `RELEASE-1.6.3.47-11051508`（versionCode `10603047`）

## 安装

从 [Releases](https://github.com/cxy0741/ScreenTool/releases) 下载 `ScreenTool.apk`（v1.4，签名 `CN=Screen Encode`，SHA-256 写在发布说明里）；想自己编译见下面“编译”一节。然后：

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
su -c "settings put system screen_encode_png_all 1"   # 编辑/裁切/标注/长截图也存 PNG（默认 0，保持系统原样 JPEG）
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

## 实现

| Hook | 目标 | 作用 |
|---|---|---|
| 1 | `android.graphics.Bitmap#compress(CompressFormat,int,OutputStream)` | 只对已经是 PNG 的调用生效：quality 拉满 100；可选先 `copy(RGBA_F16)`。**不再强改 JPEG**（见 v1.4）|
| 2 | `com.miui.screenshot.b0` 所有含 `CompressFormat` 参数的构造器 | 格式换 PNG，`e0` 的文件名模板与 MIME 随之对齐 |
| 3 | `DraftManager#isSavedAsPng` / `ScreenImageManager#isSavedAsPng` | 可选：相册编辑器（裁切/标注）与长截图保存也判定为 PNG，文件名、MIME、编码三处一致 |
| 4 | `core.util.widecolor.DisplayEnvironmentReader#readWideColorSettingEnabled`（private） | 可选：强制宽色域判定通过，保存时带 DCI-P3 / BT2020 的 iCCP |

`b0` 是保存数据对象（字段 `b`=Bitmap、`e`=CompressFormat），`e0`（`AsyncTask`）负责取名和写盘，落盘在 `h1.g$a#j()`：JPEG 分支先写 EXIF + ICC 再 compress，PNG 分支直接 compress。因此只改格式不需要碰写盘逻辑。

> 关键教训（v1.4）：JPEG 分支的输出流是一个专用包装流（负责写 EXIF/ICC 头），在 `Bitmap#compress` 那一层把入参改成 PNG，等于往 JPEG 包装器里塞 PNG 数据，结果是坏文件、保存直接失败。改格式必须改在“拿格式做决定”的源头。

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
- 长截图本身是超大位图，转 PNG 后体积可达几十 MB，保存会慢一点；关掉 `screen_encode_png_all` 则保持系统原样的 JPEG。
- 开启 `screen_encode_png_all` 后，分享/导出路径也可能输出 PNG，个别三方 App 对内容与后缀不一致的文件会犯傻，遇到就把它关掉。
- 不动分辨率、DPI、EXIF，只改编码格式与色彩描述。

## 关于检测

模块必然保留三处指纹，任何 Xposed 模块都躲不掉：

1. `assets/xposed_init`（LSPosed 的入口声明）
2. `<meta-data android:name="xposedmodule">`（LSPosed 靠它识别模块）
3. dex 中对 `de.robv.android.xposed.*` 的类型引用（入口类必须实现 `IXposedHookLoadPackage`）

`xposedscope` 会额外多一行目标包名，但它只暴露本模块就是给截屏用的，不影响其它检测面。

本项目已尽量收敛：无权限、无组件、不落文件、默认不打日志、键名与签名中性化。真要挡住“枚举已安装应用 + 扫 dex 特征”的检测，请配合 HMA 之类的应用列表隐藏工具，并把本模块从所有非目标应用的作用域里拿掉。

## 更新记录

- **v1.4** — 修复编辑/裁切/长截图保存失败：不再在 `Bitmap#compress` 层硬改格式，改为在 `isSavedAsPng()` 源头判定；`screen_encode_png_all` 含义改为“编辑/裁切/长截图也存 PNG”
- **v1.3** — 作用域声明双写（`assets/xposedscope` + `res/values/arrays.xml`），兼容只认 meta-data 写法的 LSPosed 版本；构建脚本支持资源编译；README 补安装与验证流程
- **v1.2** — 新增 `assets/xposedscope`，作用域页“推荐应用”可直接列出截屏
- **v1.1** — 隐藏性加固：包名 `com.screen.encode`、入口类 `Init`、日志默认关闭、设置键中性化、中性签名 DN、dex 去调试信息、精简 meta-data，并对成品 APK 做指纹体检
- **v1.0** — 首版：PNG 无损 + 可选 RGBA_F16 / 广色域

## 声明

本项目的代码由 AI 辅助生成，作者已逐行审查、编译并在真机上验证过功能（见“测试环境”）。模块做了什么、hook 了哪些方法，都在“实现”一节里写清楚了，可以对着 smali 自行核对。

## License

**PolyForm Noncommercial License 1.0.0**，全文见 [LICENSE](LICENSE)。

- 个人折腾、学习、非商业项目：免费，可以改、可以转发（转发时带上许可文本或链接）；
- 慈善、教育、公共科研、公共安全与卫生、环保、政府机构：同样算非商业用途，免费；
- 商业用途（含在公司业务里使用）需要单独授权。

这是 source-available 许可，禁止商业使用不符合 OSI 的开源定义，GitHub 会标为“Other”。
