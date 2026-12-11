# REDDOT Catalog Live 0.4.1

这是 REDDOT Android Demo 的官网版，安装包 ID 为 `com.reddot.cataloglive`，可与 v0.3.0 并存。界面沿用英文、原版 REDDOT Logo 和直角样式。

## 在 Windows 构建

1. 安装 JDK 17 或更新版本、Android SDK Platform 36 和 Build Tools 36.0.0。Android Studio 自带的 JBR 可以供脚本使用。
2. 在 PowerShell 7 中进入源码目录，运行 `.\build-demo.ps1`。也可以通过 `-Sdk` 和 `-Java` 指定 SDK 与 JDK 的目录。
3. 安装 `build\local\REDDOT-Catalog-Live.apk`，例如运行下面的 ADB 命令。

~~~powershell
.\build-demo.ps1
adb install -r --no-incremental build\local\REDDOT-Catalog-Live.apk
~~~

脚本通过本地 SDK 构建，无需在线下载构建依赖。可使用 Android Studio 打开根目录编辑项目。源码含 [jsoup](https://jsoup.org/) 1.24.1 和 MIT 许可证。脚本会在 `build\local` 生成或复用 Demo 调试签名密钥。Android 要求更新 APK 使用同一签名证书。请在持续开发时保留自己的构建密钥。

## 数据流程

- Java 通过普通 HTTPS GET 读取官网公开 HTML。WebView 加载本地界面资产，并通过 Java 桥接接收提取后的 JSON。
- 产品入口为官网 `/products`，读取产品导航和分类目录。若该入口无法解析，则尝试首页的产品导航。预置的 `All` 筛选聚合各分类。官网的 `All Products` 汇总页在验收时没有主列表。
- 产品读取各分类的主列表，跟随列表分页链接，并按官网产品 ID 和规范化 URL 去重。型号搜索检查当前分类在本机已读的型号索引，选 `All` 可覆盖全部已读分类。
- 产品详情、新闻正文、图片和 PDF 按需读取。新闻列表从 `/newslist-1` 开始跟随分页并显示官网发布的封面。详情在正文前显示文章首图。公司介绍可从 `/company-profile` 读取，视频和邮箱交给系统应用打开。
- 目录、详情和新闻在应用文件目录存储成功解析的数据，媒体存入 Android 应用缓存。启动应用或返回前台时自动刷新，先显示已有缓存。刷新失败会保留可用数据并提供 `Retry`。单个分类失败时可继续更新其他分类，失败分类保留上次完整列表。
- 收藏保存在本机，优先用官网产品 ID，缺少 ID 时使用规范化详情 URL。收藏记录保留型号和链接，便于重新打开。

## 本地 HTML 样本验收

样本位于 `fixtures/app/assets/fixtures`。测试 APK 使用同一 Java 解析、缓存和 WebView 界面，替换 HTML 来源，并使用独立包名 `com.reddot.catalogfixture`。

~~~powershell
.\build-demo.ps1 -Fixture
adb install -r --no-incremental build\local\REDDOT-Catalog-Fixtures.apk
python fixtures\verify-fixtures.py
~~~

脚本用 ADB 验证刷新后出现新分类和第 2 页的产品、去除重复项，以及 HTTP 403、空列表、结构变化、超时和恢复。样本与测试入口仅打包到测试 APK。
