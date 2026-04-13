# 蓝牙媒体助手

一个面向 `LSPosed/vector` 的模块，用于在锁屏与解锁时，自动切换指定蓝牙设备的“媒体音频”开关。

## 功能

- 锁屏或灭屏时：
  `connectionPolicy = 100`，随后调用 `connect()`
- 解锁时：
  `connectionPolicy = 0`，随后调用 `disconnect()`
- 支持在设置页里选择 1 个固定的已配对蓝牙音频设备
- 当前作用域目标：
  `com.android.bluetooth`

## 当前实现

- Hook 目标：
  `com.android.bluetooth.a2dp.A2dpService`
- 模块包名：
  `com.humiles.vectorbtmediaauto`
- 当前版本：
  `1.1.0`

## 已验证环境

- Xiaomi 10 Pro
  HyperOS 1
- Xiaomi 17 Pro
  HyperOS 3

## 构建

```sh
cd /Users/miles/vector_bt_media_auto
sh build.sh
```

默认输出：

- `build/bt-media-helper-v1.1.0.apk`

## 安装

```sh
adb install -r build/bt-media-helper-v1.1.0.apk
```

安装后在 `LSPosed/vector` 中：

- 启用模块
- 作用域只勾选：
  `com.android.bluetooth`

## 签名

本项目支持 release 签名构建。

本地签名配置文件默认读取：

- `signing/release-signing.env`

仓库中只提供模板：

- `signing/release-signing.env.example`

请自行复制并填写真实签名信息，模板文件不会用于真实签名。

## 许可证

MIT
