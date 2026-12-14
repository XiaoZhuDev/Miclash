# Miclash

Android 上的开源网络客户端。把实时速率、当前策略和连接状态放在同一屏里。

**[下载 Android 安装包](https://github.com/hunnsyueraa/Miclash/releases/download/v2.0.0/Miclash-2.0.0-arm64.apk)**　·　[版本说明与校验文件](https://github.com/hunnsyueraa/Miclash/releases/tag/v2.0.0)　·　[动效预览](https://github.com/hunnsyueraa/Miclash/releases/download/v2.0.0/Miclash-Motion.png)

![Miclash 连接卡片的离线渲染示意](docs/dashboard.png)

*上图为动效设计的离线渲染，未使用真实连接数据。*

## 下载与试用

在本仓库 **Releases** 中选择 **Miclash 2.0.0**，下载 `Miclash-2.0.0-arm64.apk`。适用于 **Android 8.0 及以上的 ARM64 手机**。本次发布仅含 Android 版。

- 使用 1.3.0 同一签名的用户可以直接覆盖安装。下载完整性可对照随包提供的 `SHA256SUMS.txt`。
- 应用不内置订阅或节点服务。只导入自己信任并有权使用的配置。
- 当前为试用版本。已通过本地 Go 测试、APK 签名与对齐校验，尚未完成 Android 真机安装、联网和动效测试。
- 反馈问题时请写明手机型号、Android 版本和复现步骤。请勿提交订阅链接、账号、密钥或未打码的日志。

## 2.0 有哪些变化

- 在首页轻触或划过光带，曲线会随手势弯折。连接状态变化时，光带颜色与按钮同步过渡。
- 下载与上传分别绘制曲线，显示当前速率与累计流量。光带仅用于展示状态。
- 策略组支持组内搜索、排序和延迟测试，切组时可保留浏览位置。
- 浅色与深色主题、滑动导航和启动字标动画。系统关闭动画时，首页可直接显示。

## 首次使用和升级

- 首次使用可在配置页添加 HTTPS 订阅或通过系统文件选择器读取本地 YAML、通用节点列表。订阅和节点用 Android Keystore 与 AES-GCM 保存在本机。谨慎使用未加密的 HTTP 链接。
- 从 1.0.0 升级后，原有节点会在本地迁移。旧版没有保存分组和原始规则，需在配置页点一次“更新订阅”重新取得。更新失败时保留原配置。多个配置按链接区分，导入新链接会将它设为当前配置。
- 代理页顶部可切换策略组。手动组点按选项生效，长按可进入子组或测试单个节点。可搜索、按延迟或名称排序、测试整组。自动测速使用 Apple 的网络检测地址。测速会经过各节点，产生少量流量。
- 首页授权 Android VPN 后连接。规则模式使用可识别的订阅规则，未匹配时使用默认出口。全局模式使用默认出口，直连模式不经代理。手动组和模式切换适用于新连接，已有连接可在活动连接中关闭。按应用排除、切换配置或修改自定义规则前需断开。可从系统面板添加快捷开关。
- 配置页支持查看规则和添加自定义域名后缀。新添加的规则优先，可以选默认出口、直连或拒绝。分应用设置仅列出有启动入口的应用。VPN 排除 Miclash 自身，避免回环。

## 支持范围

支持含本地节点的 Clash YAML、Base64 或普通链接列表。单份上限 4 MiB、1024 个节点，读取前 96 个策略组及最多 10000 条受支持的规则。支持 select、url-test、fallback、load-balance 和嵌套组。内置默认出口与自动选择。兼容 DOMAIN、DOMAIN-SUFFIX、DOMAIN-KEYWORD、IP-CIDR、IP-CIDR6、MATCH。当前 VPN 只接管 IPv4。没有断网保护，断开后使用系统网络。

仅提取受支持的配置。远程 providers、RULE-SET、地理数据库、脚本和第三方监听器不加载，部分复杂过滤表达式及参数可能无法还原。没有导入规则时使用局域网、.cn 和 .local 直连的内置规则。未实现 WebDAV、完整配置编辑器、DNS 日志和其他平台客户端。DNS 使用 Mihomo fake-ip 与加密 DNS 223.5.5.5、1.1.1.1。实时连接仅在本机显示，不保存浏览记录。

## 从源码构建

使用 Python 3.11+、JDK 21、Go 1.27、Android SDK 平台 36 或 36.1、Build Tools 36.0.0 和 NDK r28c。将 ANDROID_HOME、ANDROID_NDK_HOME 和 JAVA_HOME 指向对应目录，将 Java、Go 和 Go 的 bin 目录加入 PATH。

```sh
go install golang.org/x/mobile/cmd/gomobile@v0.0.0-20261210021432-8278c22f72ca
go install golang.org/x/mobile/cmd/gobind@v0.0.0-20261210021432-8278c22f72ca
cd core
go test -count=1 ./...
cd ..
python build.py
```

成品默认位于 dist。首次构建会在项目同级 orbit-private 目录创建本地签名密钥和随机密码，请私下保存，不要提交或分享。自行构建与发布版 APK 的签名不同，无法相互覆盖安装。

本项目采用 GPL-3.0，包含 Mihomo v1.19.34，依赖版本及校验值见 core/go.mod 和 core/go.sum。图标及地图授权见 android/assets。未包含私人订阅、私钥或测试节点服务。
