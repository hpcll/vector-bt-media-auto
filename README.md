# 蓝牙媒体助手

`蓝牙媒体助手` 是一个面向 `LSPosed / vector` 的模块，用于在**锁屏 / 熄屏**与**解锁 / 亮屏**时，自动切换指定蓝牙设备的“媒体音频”开关。

它适合这样的场景：

- 锁屏后希望自动恢复某个蓝牙设备的媒体音频
- 解锁后希望自动关闭某个蓝牙设备的媒体音频
- 需要长期固定控制某一副耳机 / 眼镜，而不是手动进设置页反复点开关

---

## 功能特性

- 支持在模块设置页中选择 **1 个固定蓝牙设备**
- 支持**总开关**
  - 不想用时可直接关闭功能
  - 关闭后无需重启手机
- 锁屏 / 熄屏时：
  - `connectionPolicy = 100`
  - 随后尝试 `connect()`
- 解锁时：
  - `connectionPolicy = 0`
  - 随后尝试 `disconnect()`
- 未选择目标设备时：
  - **不会执行任何自动切换逻辑**

---

## 实现说明

当前模块通过 Hook 蓝牙进程来工作，核心目标包括：

- `com.android.bluetooth`
- `com.android.bluetooth.a2dp.A2dpService`
- `com.android.bluetooth.btservice.AdapterService`

目前采用多入口初始化方式，以提升不同系统版本上的稳定性：

- `AdapterService.onCreate()`
- `AdapterService.start()`
- `AdapterService.getAdapterService()`
- `A2dpService.onCreate()`
- `A2dpService.start()`
- `A2dpService.getA2dpService()`

---

## 已验证环境

- Xiaomi 10 Pro
  - HyperOS 1
- Xiaomi 17 Pro
  - HyperOS 3

说明：
- 不同 HyperOS / Android 版本下蓝牙初始化时机不一致
- 某些机型可能仍需额外兼容处理

---

## 安装要求

在使用本模块前，请确保：

- 已 root
- 已安装并启用 `LSPosed / vector`
- 已授予模块必要的蓝牙权限

---

## 安装方法

下载安装包后执行：

```sh
adb install -r build/bt-media-helper-v1.1.0.apk
```

或者直接在手机上手动安装 APK。

安装后请在 `LSPosed / vector` 中：

1. 启用模块 `蓝牙媒体助手`
2. 作用域只勾选：
   - `com.android.bluetooth`
3. 重启手机

---

## 使用方法

1. 打开模块设置页
2. 在已配对设备列表中选择目标设备
3. 按需开启 / 关闭“启用自动切换”
4. 重启一次手机后开始使用

建议：

- 首次选择目标设备后，重启一次手机
- 如果只是临时停用功能，直接关闭总开关即可，不必重启

---

## 项目信息

- 模块名称：`蓝牙媒体助手`
- 包名：`com.humiles.vectorbtmediaauto`
- 当前版本：`1.1.0`

---

## 本地构建

```sh
cd /Users/miles/vector_bt_media_auto
sh build.sh
```

默认输出：

- `build/bt-media-helper-v1.1.0.apk`

---

## 签名

本项目支持 release 签名构建。

默认会读取本地签名配置：

- `signing/release-signing.env`

仓库中仅提供模板：

- `signing/release-signing.env.example`

请自行复制模板并填写真实签名信息。  
模板文件不会用于真实签名。

---

## 开源协议

MIT
