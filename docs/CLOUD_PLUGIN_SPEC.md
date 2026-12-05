# 云曲库插件与查询规范

版本：1.0
适用于萤火琴匣 1.10.x

## 1. 概述

云曲库是可选联网功能，默认关闭。插件是一个 zip 包，包内的 `cloud-plugin.json` 用声明式字段描述服务器地址、查询路径、响应字段、鉴权与谱面解码方式。应用**不执行插件里的任何代码**，也不会访问插件声明之外的地址。

查询统一走同一个通用引擎：索引、服务端搜索、取谱、收藏和索引版本检查都由 manifest 配置，不需要为每个曲库单独发版。

默认只接受 HTTPS。确需连接可信内网或自建 HTTP 服务时，用户需要在「设置 → 云曲库」中显式打开「允许 HTTP 插件」。

### 1.1 快速开始

1. 先准备一个只含 `cloud-plugin.json` 的 zip。最小配置只需要 `api`、`base`、`indexPath`、`indexListPath`、`indexNameField`、`songPath` 和 `songField`；如果列表项没有 ID，再补 `indexIdField` 或 `idPattern`。
2. 把 zip 放进手机后导入，打开应用内的插件自检。自检没有「错误」级问题后，再加载索引和取一首谱验证字段路径。
3. 需要分页、搜索、收藏或签名时，再逐步增加对应字段。每加一组字段就重新自检一次，避免一次改太多导致定位困难。

最小可运行示例见第 7 节；字段含义见第 3 节。

## 2. 插件包结构

```text
my-plugin.zip
├─ cloud-plugin.json     必需
└─ tls/                  可选
   ├─ ca.pem             自签 CA
   └─ client.p12         双向 TLS 客户端证书
```

- `cloud-plugin.json` 可以放在 zip 根目录，也可以套一层文件夹。
- `tls/ca.pem` 只对当前插件的 `base` 主机生效；`tls/client.p12` 需要用户安装时输入口令。
- zip 内的其它文件会被忽略。manifest 上限 64 KB，CA 上限 256 KB，客户端证书上限 1 MB。
- 不要在插件里放 CA 私钥、服务器私钥或任何可执行文件。

## 3. manifest 字段

### 3.1 基本字段

| 字段 | 必填 | 说明 |
|---|---|---|
| `id` | 否 | 插件标识，缺省取 zip 文件名；只允许字母、数字、点、下划线、横线，最长 40 |
| `name` | 否 | 显示名称，建议不超过 12 个字符 |
| `api` | 是 | 插件身份标签；新插件建议写 `http` |
| `base` | 是 | 服务器根地址，不能带路径；默认只允许 `https://` |
| `description` | 否 | 插件说明 |
| `userAgent` | 否 | 请求使用的 User-Agent |
| `headers` | 否 | 所有请求共用的请求头 |
| `connectTimeoutMs` | 否 | 连接超时，1000–120000，默认 8000 |
| `readTimeoutMs` | 否 | 读取超时，1000–120000，默认 15000 |

### 3.2 索引

| 字段 | 说明 |
|---|---|
| `indexPath` | 列表接口路径，例如 `/api/list` |
| `indexMethod` | `GET` / `POST` / `PUT` / `PATCH` / `DELETE`，默认 `GET` |
| `indexParams` / `indexBody` / `indexContentType` | 固定参数、请求体和 Content-Type |
| `indexHeaders` | 只用于索引请求的请求头 |
| `indexListPath` | 列表在响应 JSON 中的路径，例如 `data` 或 `data.list`；留空表示根数组 |
| `indexNameField` | 曲名字段，默认 `name` |
| `indexIdField` | 曲目 ID 字段；没有 ID 时可以留空 |
| `indexFileSuffix` | 只保留指定后缀的条目，例如 `.txt` |
| `indexCodeField` / `indexCodeValues` | 业务状态码字段与允许值，例如 `code` / `200` |
| `indexPageParam` / `indexLimitParam` | 页码与每页数量的参数名 |
| `indexStartPage` | 起始页码，默认 1 |
| `indexPageSize` | 每页数量，默认 20 |
| `indexPages` | 首次加载的页数；0 表示只加载一页 |
| `indexPageDelayMs` | 翻页间隔，默认 0 |
| `indexTotalField` / `indexHasMoreField` | 总条数 / 是否还有下一页的字段路径 |
| `indexVersionPath` / `indexVersionField` | 可选的索引版本接口与字段；版本相同直接使用本地缓存 |

### 3.3 搜索

| 字段 | 说明 |
|---|---|
| `searchPath` | 搜索接口路径；留空则只过滤已加载的索引 |
| `searchParam` | 关键词参数名；留空表示不启用服务端搜索 |
| `searchMethod` / `searchHeaders` / `searchParams` / `searchBody` / `searchContentType` | 搜索请求配置 |
| `searchListPath` | 搜索结果在响应中的路径，默认沿用 `indexListPath` |
| `searchPageParam` / `searchLimitParam` | 搜索结果分页参数 |

### 3.4 取谱

| 字段 | 说明 |
|---|---|
| `songPath` | 取谱接口路径，可包含 `{id}`、`{musicId}`、`{songId}` 等占位符 |
| `songMethod` / `songHeaders` / `songParams` / `songBody` / `songContentType` | 取谱请求配置 |
| `songField` | 谱面在响应中的字段，例如 `data` 或 `js` |
| `songCodeField` / `songCodeValues` | 取谱业务码字段与允许值 |
| `songIdParam` | ID 参数名；路径中已有 `{id}` 时可留空 |
| `songNameParam` | 按文件名取谱时使用的参数名 |
| `idPattern` | 从列表项名称中提取 ID 的正则，必须包含一个捕获组 |

### 3.5 收藏与版本

| 字段 | 说明 |
|---|---|
| `favoritesPath` | 云端收藏接口路径；留空则不请求 |
| `favoritesListPath` / `favoritesNameField` / `favoritesIdField` | 收藏列表字段 |
| `favoritesMethod` / `favoritesHeaders` / `favoritesParams` / `favoritesBody` | 收藏请求配置 |
| `indexVersionPath` / `indexVersionField` | 索引版本检查 |
| `indexVersionHeaders` / `indexVersionParams` | 版本请求配置 |

### 3.6 鉴权

| 字段 | 说明 |
|---|---|
| `key` | 签名密钥；只保存在本机插件配置中，不写入日志 |
| `integrity` | 可选的完整性变量，通常为 APK 证书摘要 |
| `authScope` | `song` / `index` / `search` / `favorites` / `version` / `all`，默认 `song` |
| `authTemplate` | 签名原文模板；各请求可用 `indexAuthTemplate`、`songAuthTemplate` 等覆盖 |
| `authAlgorithm` | `md5` / `sha256` / `hmac-sha256` |
| `authEncoding` | `hex` / `base64` |
| `authIn` | `query` 或 `header` |
| `authName` | 签名参数名或请求头名 |
| `authValueTemplate` | 签名值的包装，例如 `{signature}` 或 `Bearer {signature}` |

签名模板支持以下变量：

```text
{name} {id} {key} {timestamp} {timestampSec} {nonce} {uuid}
{path} {query} {body} {method} {integrity} {clientVersion} {deviceName}
```

示例：

```json
{
  "authScope": "song",
  "authTemplate": "{name}{key}{timestamp}{nonce}",
  "authAlgorithm": "md5",
  "authEncoding": "hex",
  "authIn": "query",
  "authName": "signature"
}
```

### 3.7 谱面解码

| 字段 | 说明 |
|---|---|
| `scoreEncoding` | `plain` / `none` / `base64` / `aes-128-ctr` / `aes-128-cbc` / `aes-256-ctr` / `aes-256-cbc` / `aes-128-ecb` / `aes-256-ecb` |
| `scorePrefix` | 解码前去掉的固定前缀，例如 `v1:` |
| `scoreKey` | AES 密钥；留空时回退到 `key` |
| `scoreKeyEncoding` | `utf8` / `hex` / `base64` |
| `scoreIvMode` | `prefix` / `fixed` / `none` |
| `scoreIv` / `scoreIvEncoding` / `scoreIvLength` | 固定 IV 或载荷前缀 IV 的配置 |
| `scoreCharset` | 解码后文本编码：`utf8` / `auto` / `utf16le` / `utf16be` / `gbk` |
| `scoreAllowPlain` | 是否允许服务端直接返回明文 JSON |

没有配置解码方式时按明文处理。

## 4. 查询流程

### 4.1 索引

1. 请求 `base + indexPath`。
2. 按 `indexListPath` 取出数组；根数组也可以。
3. 用 `indexNameField` 和 `indexIdField` 解析曲目；只保留 `indexFileSuffix` 匹配的条目。没有 ID 时，列表项名称可以直接带 `#id` 并用 `idPattern` 提取。
4. 分页时递增 `indexPageParam`，每次请求 `indexLimitParam` 指定的数量，最多加载 `indexPages` 页。
5. 如果声明了 `indexVersionPath`，先请求版本接口；版本相同直接使用本地索引缓存，版本不同才重新拉取。

### 4.2 搜索

设置 `searchPath` 和 `searchParam` 后，搜索框会请求服务端，而不是只过滤已加载的索引。搜索结果使用与索引相同的字段解析和分页规则。未配置服务端搜索时，应用只在本地索引中过滤。

### 4.3 取谱

- 列表项带 ID 且 `songPath` 包含 `{id}` 时，直接替换占位符。
- 没有 `{id}` 时，用 `songIdParam` 作为参数发送 ID。
- 只有文件名时，用 `songNameParam` 发送名称。
- 响应按 `songField` 取谱面内容，按 `scoreEncoding` 解码，校验 `songNotes` 非空后保存。

### 4.4 保存

下载的谱面保存到 `Sky音乐/云曲库/<插件名>/`。主界面下载后进入预览页，不自动播放；悬浮面板下载后保持暂停，由用户点击播放。同名文件直接复用。

## 5. 响应与错误

- 索引、搜索、取谱和收藏都按 JSON 解析；字段路径使用 `a.b.c` 形式，数组下标可写 `data[0]`。
- `indexCodeField` / `songCodeField` 配置业务码后，码值不在允许列表时视为失败。
- 网络超时、HTTP 4xx/5xx 和 JSON 解析失败都会在插件自检或界面中给出提示，不写入半份文件。
- `retryCount` / `retryDelayMs` / `retryBackoff` 控制重试；默认不重试。

## 6. 安全要求

- 默认 HTTPS；HTTP 仅限用户显式允许的可信地址。
- 插件不能执行代码，不能读取本机文件，不能调用应用内部接口。
- `key` / `scoreKey` 只保存在应用私有目录；界面只显示指纹，不显示明文。
- 不要把密钥、证书私钥或真实服务器凭据提交到公开仓库。
- 插件作者应自行确认服务端授权、数据来源和使用条款。

## 7. 最小示例

```json
{
  "id": "example",
  "name": "示例曲库",
  "api": "http",
  "base": "https://cloud.example.com",
  "indexPath": "/api/list",
  "indexListPath": "data",
  "indexNameField": "name",
  "indexIdField": "id",
  "songPath": "/api/song",
  "songIdParam": "id",
  "songField": "data",
  "description": "替换成自己的接口；安装前先用应用内的自检。"
}
```

Schema 见 [`cloud-plugin.schema.json`](cloud-plugin.schema.json)，可直接放进 VS Code / IntelliJ 做补全和校验。

## 8. 发布前检查

- [ ] `id`、`name`、`api` 合法且唯一
- [ ] `base` 不含路径，使用 HTTPS（或明确告知用户需要 HTTP）
- [ ] 索引、搜索、取谱路径和字段与实际响应一致
- [ ] 分页参数、起始页和每页数量匹配服务端
- [ ] ID / 名称取谱至少有一条路径可用
- [ ] 签名模板中的变量都有来源，算法和编码正确
- [ ] AES 密钥、IV、前缀和字符集与谱面实际格式一致
- [ ] 自检没有「错误」级问题
- [ ] 不在插件或文档中放真实密钥

## 9. 常见问题

| 现象 | 先检查 |
|---|---|
| 索引为空或数量不对 | `base` 是否只写到主机、`indexPath` 是否正确、`indexListPath` 是否指向数组、`indexNameField` / `indexIdField` 是否匹配响应、`indexFileSuffix` 是否过滤过严、`indexCodeField` / `indexCodeValues` 是否把成功响应当成失败 |
| 搜索没有请求服务器 | 必须同时配置 `searchPath` 和 `searchParam`；只配置其中一个时，应用会退化为本地过滤 |
| 取谱 404 或提示缺少 ID | 检查 `songPath` 是否包含 `{id}`，或 `songIdParam` / `songNameParam` 是否与服务端参数一致；列表项没有可用 ID 时补 `indexIdField` 或 `idPattern` |
| 签名校验失败 | 检查 `authScope` 是否覆盖当前请求、模板变量是否都有值、`authAlgorithm` / `authEncoding` / `authIn` / `authName` 是否与服务端一致；同时确认手机时间准确 |
| AES 解码失败或谱面乱码 | 检查 `scoreEncoding`、`scoreKeyEncoding`、`scoreIvMode`、`scorePrefix`、`scoreCharset`；服务端直接返回明文时确认 `scoreAllowPlain` |
| HTTPS / 证书报错 | 确认 `base` 使用 HTTPS 且证书链完整；自签 CA 放在 `tls/ca.pem`。只有确认服务可信时才打开「允许 HTTP 插件」 |
| 自检出现「错误」 | 先按提示修正再安装；不要带着错误级问题导入，否则索引或取谱失败时很难判断是字段还是网络问题 |

错误信息只描述失败的阶段和字段，不会输出 `key` / `scoreKey` 明文。排查时也不要把他人的真实密钥贴进 issue。
