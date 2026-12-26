# 更新记录

## v1.4
- 修复：编辑 / 裁切 / 标注 / 长截图保存失败
  - 原因：v1.3 在 `Bitmap#compress` 这一层把 JPEG 入参硬改成 PNG，而 JPEG 分支下游是专用 EXIF/ICC 包装流，导致写出坏文件
  - 改法：`Bitmap#compress` 只在入参已是 PNG 时处理（quality 100 + 可选 RGBA_F16）；编辑器与长截图改为 hook `DraftManager#isSavedAsPng` / `ScreenImageManager#isSavedAsPng`，从格式源头判定
- `screen_encode_png_all` 含义变为“编辑/裁切/长截图也存 PNG”，默认关（关时保持系统原样 JPEG）
- `build.sh` 修正签名后自检的文件名（`ScreenshotTuner.apk` → `ScreenTool.apk`）

## v1.3
- 作用域声明双写：`assets/xposedscope`（纯文本）+ `res/values/arrays.xml`（`string-array` + meta-data 引用），兼容不同 LSPosed 版本
- `build.sh` 支持资源编译（`aapt2 compile --dir res`）
- README 补完整安装、验证与排障流程

## v1.2
- 新增 `assets/xposedscope`（`com.miui.screenshot`），LSPosed 作用域页“推荐应用”可直接列出截屏

## v1.1
- 隐藏性加固：
  - 包名 `com.doubao.sstuner` → `com.screen.encode`，入口类 `MainHook` → `Init`
  - 日志 TAG 中性化且默认关闭（`screen_encode_log` 才输出）
  - 设置键改名 `screen_encode_*`，不带模块特征
  - 签名证书 DN 中性化，META-INF 为 `S.SF` / `S.RSA`
  - `javac -g:none` 去除 dex 调试信息
  - 精简 meta-data（去掉 `xposeddescription`、`xposedsharedprefs`）
  - 0 权限、0 组件、不落文件
- 成品 APK 指纹体检：全包搜 `doubao|sstuner|豆包|mainhook|lsposed|magisk|riru|zygisk` 零命中

## v1.0
- 首版：强制截屏保存为 PNG（quality 100）、可选 `RGBA_F16`（16bit 容器）与强制广色域 ICC
- 三个 hook 点：`Bitmap#compress`、`com.miui.screenshot.b0` 构造器、`DisplayEnvironmentReader#readWideColorSettingEnabled`
