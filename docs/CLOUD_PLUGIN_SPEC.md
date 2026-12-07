# 云曲库插件规范

本文是萤火琴匣 `1.9.x` 的**云曲库插件**格式说明，面向插件作者和需要自己维护插件的人。

插件是**声明式**的：zip 以 `cloud-plugin.json` 为主，声明服务器地址、接口路径、响应字段和鉴权方式；可选带 `tls/ca.pem` / `tls/client.p12` 作为按插件证书。应用**不执行插件里的任何代码**，因此插件不能访问本机文件，也不能调用应用内部接口。

所有云曲库统一走**声明式通用引擎**：插件 manifest 自己声明路径、参数、签名、请求方法、响应字段、分页和谱面编码。App 不再为具体曲库写单独适配器；早期版本的官方插件包在读取时只补一次兼容字段（历史标识不在文档里列出），请求仍走同一套引擎。

---

## 0. 作者快速开始

### 0.1 最短流程

1. App 里进入「云曲库 → 已安装插件 → 安装」，点「导出插件模板」，得到
   `cloud-plugin.template.json`；
2. 按自己的服务端改字段；
3. 把 `cloud-plugin.json` 放在 zip 根目录（或套一层文件夹），需要时加 `tls/ca.pem`；
4. 在 App 里安装，点该插件的「自检」；
5. 自检没有「错误」再分发。带「注意」不阻止安装，但建议处理。

最小可用 manifest：

```json
{
  "id": "example",
  "name": "示例曲库",
  "api": "http",
  "base": "https://cloud.example.com",
  "indexPath": "/api/list",
  "songPath": "/api/song",
  "indexListPath": "data",
  "songField": "data",
  "indexNameField": "name",
  "indexIdField": "id",
  "songIdParam": "id"
}
```

### 0.2 自检会检查什么

App 内置两级检查，安装和自检共用同一套规则：

| 级别 | 行为 | 典型问题 |
|---|---|---|
| 错误 | **阻止安装** | 缺路径、AES 没密钥、固定 IV 为空、`idPattern` 非法 |
| 注意 | 允许安装，自检提示 | 分页字段没配 `indexPageParam`、搜索/收藏字段没开、`songIdParam` 没有 id 来源、未知占位符 |
| 通过 / 信息 | 只展示 | TLS 模式、索引条数、首曲、取谱结构 |

「自检」还会真实请求：

- 索引：数量、耗时、首项；
- 搜索：仅在 `searchParam` 非空且取到首曲时；
- 云端收藏：`favoritesPath` 存在时；
- 索引版本：`indexVersionPath` 存在时；
- 取谱：第一首，检查内容是否像 JSON 谱面；
- 密钥：`probeKey()` 的结果。

网络错误会写进报告，不会让 App 崩溃；报告里的请求只发往插件声明的 `base`。

### 0.3 常见「不自洽」

这些组合在运行时会得到空列表或无效请求，自检会提示：

- `indexPages > 1` 或 `indexLimitParam` 有值，但 `indexPageParam` 为空 → 服务端收不到页码；
- `indexTotalField` / `indexHasMoreField` 只是响应元数据（总数 / 是否还有下一页），单独声明不算分页，不会提示；
- `key` 只声明、但 `headers` / `params` / `body` / 签名模板里都没有 `{key}` → 密钥不会参与请求；
- 配了 `searchPath` / `searchParams`，但 `searchParam` 为空 → 搜索根本不会发；
- 配了 `favoritesListPath` / `favoritesParams`，但 `favoritesPath` 为空 → 收藏不会请求；
- `songIdParam` 有值，但 `indexIdField` 为空、路径/参数/body 也没有 `{id}` → 取谱 id 永远为空；
- `indexIdField` 有值，但取谱没有 `songIdParam` 或 `{id}` → id 被丢掉；
- `scoreEncoding` 是 AES，但 `scoreKey` 和 `key` 都为空；
- `scoreIvMode=fixed`，但 `scoreIv` 为空；
- 签名模板里写了 `{foo}` 这种未定义占位符；
- `GET` 方法里写了 body（不会发送）。

### 0.4 模板与 schema

- 模板：App 内「导出插件模板」生成 `cloud-plugin.template.json`；
- Schema：`docs/cloud-plugin.schema.json`，可在 VS Code / IntelliJ 里给 manifest 做补全和校验；
- 示例：`docs/examples/cloud-plugin.example.json`。

---

## 1. 功能边界

云曲库是**可选联网功能**，默认关闭。

- 设置里打开「云曲库」总开关时，会弹出联网提示，要求用户自行确认插件来源和安全；
- 关闭总开关后，主界面底栏不显示「云曲库」tab，悬浮面板也不显示插件分类；
- 开启后：
  - 主界面出现独立的「云曲库」tab，一个已安装插件就是一个分类；
  - 悬浮面板的「全部 / 收藏」右边按插件名前缀显示分类；
  - 云端谱面按需下载，不自动整库拉取；
  - 主界面下载后进入**预览页**，由用户点播放；
  - 悬浮面板点云端曲是“下载到二级播放条并保持暂停”，由用户点播放。

云曲库的云端曲目可以单独收藏，收藏键按插件隔离；插件声明 `favoritesPath` 时还会合并显示服务器收藏；默认只读，声明 `favoritesSync` 后才会把收藏变化写回服务器。云端收藏不写入本地曲库收藏。

### 1.1 每个插件的 TLS（App 端配置）

TLS **不是** `cloud-plugin.json` 的字段，但插件 zip 可以选择携带按插件证书：

```text
cloud-plugin.json
tls/ca.pem          # 可选：自签 CA
tls/client.p12      # 可选：mTLS 客户端证书
```

安装时：

- `tls/ca.pem` 自动导入到该插件的证书目录；
- `tls/client.p12` 会弹出一次口令框，要求现在写入 p12 密钥；写入后才启用 mTLS，避免装完忘记口令；
- 没有证书文件的插件仍使用 Android 系统 CA。

也可以安装后在 App 内单独配置：

```text
云曲库 → 已安装插件 → 某个插件 → TLS
```

| 配置 | 行为 |
|---|---|
| 不导入（默认） | 使用 Android 系统 CA，和普通 HTTPS 一样 |
| 导入 CA | 使用用户选择的 `.crt` / `.pem`；只对这个插件的 `base` host 生效 |
| 再导入 `client.p12` | 对这个插件启用 mTLS；口令只保存在 App 私有目录 |

存储位置：

```text
filesDir/cloud_plugins/tls/<pluginId>/
  ca.pem
  client.p12
  client.pass
```

规则：

- APK 不内置任何 CA 或客户端证书；证书只属于单个插件；
- 不写 Android 系统证书库，不要求用户去系统设置安装；
- 只影响当前插件，不影响其它云曲库插件；
- 删除插件时会一起删除该插件的 TLS 目录；
- 自签证书和共享 `client.p12` 只能提高门槛，不是强身份认证；
- 服务端证书的 SAN 必须包含插件 `base` 的 host（DNS 或 IP）。

插件作者如果使用自签服务器，可以提供 `tls/ca.pem` 和可选的 `tls/client.p12`；**不要**把 CA 私钥、服务器私钥放进插件 zip。`client.p12` 会随插件分发，只能当共享门槛使用。

### 1.2 索引版本缓存和云端收藏

插件可以声明一个轻量版本接口，避免每次启动都拉整份索引：

```json
{
  "indexVersionPath": "/api/index/version",
  "indexVersionField": "data.rev",
  "favoritesPath": "/api/favorites",
  "favoritesListPath": "data.list",
  "favoritesNameField": "name",
  "favoritesIdField": "id"
}
```

行为：

- 首次加载：拉索引并保存到 `filesDir/cloud_plugins/cache/<pluginId>.json`；
- 之后先请求版本接口：版本相同直接读本地列表，不再请求完整索引；
- 版本不同才重新拉索引并覆盖缓存；
- 版本接口暂时失败时优先显示本地缓存，不显示空列表；
- 主界面「云曲库」tab、插件管理里的插件预览、悬浮窗三个入口都走同一套判据：
  版本相同只读缓存，不会每进一次页面就重下整库；
- `favoritesPath` 存在时读取插件提供的云端收藏，和本地收藏一起出现在云曲库的「收藏」筛选里；默认只读，只有声明 `favoritesSync` 才写回；
- 不声明这些字段的旧插件完全按原行为，每次重新拉索引、没有云端收藏。

### 1.3 收藏写回（可选）

默认情况下云端收藏只保存在本机。插件可以声明 `favoritesSync`，让 App 在用户收藏/取消收藏时把变化写回服务器：

```json
{
  "favoritesPath": "/api/favorites",
  "favoritesListPath": "data.list",
  "favoritesNameField": "name",
  "favoritesIdField": "id",
  "favoritesSync": "list",
  "favoritesSyncPath": "/api/favorites",
  "favoritesSyncListMethod": "PUT",
  "favoritesSyncListBody": "{\"items\":{favorites}}"
}
```

- `favoritesSync: "add"`：新加收藏时请求一条，默认 `POST`，body 为 `{"add":{favoriteJson}}`；取消收藏时改为发送一次完整列表（使用下面的 list 方法/body），让服务器能删掉该项；
- `favoritesSync: "list"`：每次收藏变化（新增或取消）后发送完整列表，默认 `PUT`，body 为 `{"items":{favorites}}`；
- 云曲库页面声明 `favoritesSync` 时会显示「上传收藏」按钮，点击后手动发送一次当前插件的完整收藏列表；不受 `add` / `list` 模式限制；
- `favoritesSyncPath` 为空时复用 `favoritesPath`；
- `{favorite}` 是去掉 `#id`/扩展名后的 token，`{favoriteJson}` 是 JSON 字符串，`{favorites}` 是 token 的 JSON 数组；
- 写回请求复用 `favoritesHeaders` / `favoritesParams` / `favoritesAuthTemplate`；签名、超时、重试与读收藏一致；
- 未声明 `favoritesSync` 的插件完全不会被写回，也不会显示上传按钮；
- 写回失败只记日志，本地收藏仍然保留；手动上传失败会提示错误。

大曲库（1 万首以上）强烈建议声明 `indexVersionPath`。以 60,753 首的自建库为例，
全量索引 gzip 后 1.14 MB，而版本响应只有 44 字节；热启动能省掉一次整库下载、
解析和缓存重写。


---

## 2. 插件包结构

插件包是普通 zip，根部（或套一层文件夹）必须包含：

```
cloud-plugin.json
```

可选携带按插件 TLS 文件：

```
tls/ca.pem
tls/client.p12
```

应用只读取 manifest 和这两个固定证书文件，zip 里的其它文件全部忽略；仍不执行任何代码。manifest 上限 64 KB，CA 上限 256 KB，客户端证书上限 1 MB。

示例：

```json
{
  "id": "legacy-a",
  "name": "示例曲库 A",
  "api": "http",
  "base": "https://cloud.example.com",
  "userAgent": "SourceApp/1.0",
  "description": "示例曲库 A，匿名读取。"
}
```

带鉴权密钥的示例：

```json
{
  "id": "legacy-b",
  "name": "示例曲库 B",
  "api": "http",
  "base": "https://cloud.example.com",
  "key": "<从插件提供方获取的取谱密钥>",
  "userAgent": "okhttp/3.x",
  "description": "示例曲库 B，取谱使用 md5 签名。"
}
```

需要请求签名的示例（案例 C）：

```json
{
  "id": "legacy-c",
  "name": "示例曲库 C",
  "api": "http",
  "base": "https://cloud.example.com",
  "key": "<HMAC-SHA256 密钥>",
  "integrity": "<APK 证书 MD5>",
  "indexPages": 2,
  "userAgent": "okhttp/4.x",
  "description": "示例曲库 C，请求带 HMAC 签名，谱面 AES-CTR 解密。"
}
```

---

## 3. 字段定义

| 字段 | 必填 | 类型 | 说明 |
|---|---|---|---|
| `id` | 否 | string | 插件唯一 id，默认取 zip 文件名。只保留 `a-z0-9._-`，最长 40 字符；同名安装会覆盖旧配置 |
| `name` | 否 | string | 显示名，默认等于 `id`。建议不超过 12 个汉字 |
| `api` | 是 | string | 插件身份 / 兼容标签，**不再代表适配器或传输协议**；官方旧包保留它们的历史标识（不在文档里列出），新插件可用 `http` 或自定义唯一名。App 始终使用通用引擎 |
| `base` | 是 | string | 默认必须是 `https://` 地址，不能带路径；在设置打开「允许 HTTP 插件」后也接受 `http://`。末尾 `/` 会被去掉 |
| `key` | 否 | string | 签名密钥；签名算法和模板由 manifest 的 `authTemplate` / `authAlgorithm` 声明。可在 App 插件页更新 |
| `integrity` | 否 | string | 签名变量 `{integrity}`，例如 APK 证书 MD5 |
| `indexPages` | 否 | int | 首屏先翻多少页；0 = 1 页。每页大小见 `indexPageSize`，之后用「加载更多」继续 |
| `userAgent` | 否 | string | 请求 User-Agent。**要写成来源 App 自己的 UA**（例如 `SourceApp/1.0`、`okhttp/3.x`、`okhttp/4.x`），不要用宿主的默认值 |
| `headers` | 否 | object | 每个请求都带的额外头，用来复刻来源 App（如 `X-Client-Type`、`Accept-Language`）；同名头以调用方为准；通用引擎的值支持占位符 |
| `indexHeaders` | 否 | object | 只作用于索引请求的头，覆盖 `headers` |
| `songHeaders` | 否 | object | 只作用于取谱请求的头，覆盖 `headers`（索引/取谱 UA 不同时靠它）|
| `connectTimeoutMs` | 否 | int | 连接超时，默认 15000；建议照抄原 App |
| `readTimeoutMs` | 否 | int | 读取超时，默认 30000；建议照抄原 App |
| `followRedirects` | 否 | bool | 是否跟随 3xx，默认 `false`（原三个 App 都不跟）|
| `spaceEncoding` | 否 | string | `percent`（默认，`%20`）或 `plus`（`URLEncoder`，案例 A） |
| `indexPath` | 否 | string | 索引接口路径，默认见下表；必须以 `/` 开头 |
| `songPath` | 否 | string | 单曲接口路径，默认见下表；必须以 `/` 开头 |
| `description` | 否 | string | 插件页副标题，建议说明来源和授权方式 |
| `indexListPath` | 否 | string | 通用引擎：索引数组在响应 JSON 中的点路径，空表示根就是数组 |
| `songField` | 否 | string | 通用引擎：单曲载荷所在字段；空表示整个响应体就是谱面 |
| `authTemplate` | 否 | string | 通用引擎：签名模板；空表示不签名 |
| `authName` | 否 | string | 通用引擎：签名参数名，默认 `signature` |
| `authIn` | 否 | string | 通用引擎：签名放在 `query` 还是 `header`，默认 `query` |
| `extraParams` | 否 | object | 通用引擎：所有请求的额外 query 参数，值支持占位符 |
| `indexParams` / `songParams` | 否 | object | 通用引擎：只给索引/取谱的 query 参数；同名时覆盖 `extraParams` |
| `indexMethod` / `songMethod` | 否 | string | `GET`（默认）/ `POST` / `PUT` / `PATCH` / `DELETE` |
| `indexBody` / `songBody` | 否 | string | POST 请求体模板；支持 `{name}`、`{nameOnly}`、`{id}`、`{key}`、`{timestamp}`、`{nonce}` |
| `indexContentType` / `songContentType` | 否 | string | POST 的 Content-Type，默认 `application/x-www-form-urlencoded` |
| `indexNameField` / `indexIdField` | 否 | string | 索引元素是对象时，从点路径取曲名和 id；有 id 时列表项写成 `曲名 #id`，供取谱回查 |
| `indexFileSuffix` | 否 | string | 索引项文件后缀过滤，如 `.txt`；对象项会自动补后缀，字符串项只做过滤 |
| `indexParser` | 否 | string | 名字列表的 JSON 读取方式：`json`（默认，org.json 建树，兼容所有结构）/ `stream`（流式只捞曲名，结构不认识会自动回退 `json`）。索引、搜索、收藏三条路径共用这个开关；对纯字符串数组没有优势，详见 4.4 的实测 |
| `indexCodeField` / `indexCodeValues` | 否 | string | 索引业务码校验，如 `code` / `1` 或 `200`；不匹配时直接报错 |
| `songCodeField` / `songCodeValues` | 否 | string | 取谱业务码校验，如 `code` / `200`；不匹配时直接报错 |
| `indexTotalField` / `indexHasMoreField` | 否 | string | 可选响应元数据点路径，如 `pagination.totalRecords` / `has_more`；只用于显示/判断是否还有下一页，单独声明不会启用分页 |
| `codeMessageField` | 否 | string | 业务码不匹配时，从响应的哪些字段取错误文案；逗号分隔，默认 `message,msg` |
| `searchParam` | 否 | string | 通用引擎的服务端搜索参数名（如 `obscure_search`）；空 = 不支持搜索 |
| `searchPath` | 否 | string | 搜索接口路径；空 = 用 `indexPath` |
| `searchPageParam` / `searchLimitParam` | 否 | string | 搜索翻页参数名，默认 `page` / `limit`；置空则不发 |
| `searchHeaders` | 否 | object | 只作用于搜索请求的头，覆盖 `headers`；值支持占位符 |
| `searchParams` | 否 | object | 只作用于搜索请求的 query 参数；和 `indexParams` 合并，同名覆盖 |
| `searchMethod` | 否 | string | 搜索请求方法，同上；空则用 `indexMethod` |
| `searchBody` / `searchContentType` | 否 | string | 搜索 POST 的 body 模板 / Content-Type；空则用索引配置 |
| `searchListPath` | 否 | string | 搜索结果的数组点路径；空则用 `indexListPath` |
| `songNameParam` | 否 | string | 取谱时自动追加 `name` 参数的名字；空 = 不自动加，仍可在 `songParams`/URL 里用 `{name}` |
| `songIdParam` | 否 | string | 取谱时自动追加 `id` 参数的名字；从曲名 `#...` 提取，配合 `indexIdField` 使用 |
| `idPattern` | 否 | string | 从曲名提取 id 的正则，必须有一个捕获组；默认 `#(\\d+)`，支持字母/UUID id |
| `authScope` | 否 | string | `authTemplate` 作用于哪些请求：`song`（默认，兼容旧插件）/ `index` / `search` / `favorites` / `version` / `all` |
| `authValueTemplate` | 否 | string | 签名值的格式；默认 `{signature}`，可写 `Bearer {signature}`、`token={signature}` |
| `indexAuthTemplate` / `songAuthTemplate` / `searchAuthTemplate` | 否 | string | 分请求签名串模板；非空时优先于 `authScope` + `authTemplate` |
| `indexResponseCharset` / `songResponseCharset` / `searchResponseCharset` | 否 | string | 响应体编码：`utf8`（默认）/ `auto` / `utf16le` / `utf16be` / `gbk` |
| `indexVersionPath` | 否 | string | 轻量索引版本接口路径；声明后 App 会先比对本地缓存版本，相同就不重拉索引 |
| `indexVersionField` | 否 | string | 版本值在响应 JSON 中的点路径；空 = 把响应文本当版本号 |
| `indexVersionHeaders` / `indexVersionParams` | 否 | object | 版本请求单独的头 / query 参数 |
| `indexVersionAuthTemplate` | 否 | string | 版本请求的签名模板；空时按 `authScope` 的 `version` / `all` 决定 |
| `favoritesPath` | 否 | string | 云端收藏接口路径；声明后 App 会读取插件提供的收藏 |
| `favoritesSync` | 否 | string | `add` = 新加收藏时写回一条、取消时写回完整列表；`list` = 收藏变化后写回完整列表；空 = 只留在本机 |
| `favoritesSyncPath` | 否 | string | 写回接口路径；空 = 复用 `favoritesPath` |
| `favoritesSyncAddMethod` / `favoritesSyncListMethod` | 否 | string | 新加/完整列表的请求方法；默认 `POST` / `PUT` |
| `favoritesSyncAddBody` / `favoritesSyncListBody` | 否 | string | 请求体模板；默认 `{"add":{favoriteJson}}` / `{"items":{favorites}}` |
| `favoritesSyncContentType` | 否 | string | 写回 Content-Type；默认 `application/json` |
| `favoritesListPath` | 否 | string | 收藏数组在响应 JSON 中的点路径；空 = 根数组 |
| `favoritesNameField` / `favoritesIdField` | 否 | string | 收藏元素是对象时取曲名 / id 的字段；空则复用索引字段 |
| `favoritesHeaders` / `favoritesParams` | 否 | object | 收藏请求单独的头 / query 参数 |
| `favoritesMethod` | 否 | string | 收藏请求方法，默认 GET |
| `favoritesBody` / `favoritesContentType` | 否 | string | 收藏 POST body / Content-Type |
| `favoritesResponseCharset` | 否 | string | 收藏响应编码，默认 `utf8` |
| `favoritesAuthTemplate` | 否 | string | 收藏请求的签名模板；空时按 `authScope` 的 `favorites` / `all` 决定 |
| `indexPageParam` | 否 | string | 通用引擎索引分页参数名（如 `page`）；空 = 不分页。声明后「加载更多」会继续翻页 |
| `indexLimitParam` | 否 | string | 索引每页条数参数名；空 = 不发 limit |
| `indexStartPage` / `indexPageSize` / `indexPageDelayMs` | 否 | int | 索引起始页（默认 1）/ 每页条数（默认 200）/ 翻页间隔毫秒 |
| `authAlgorithm` | 否 | string | 通用签名算法：`md5`（默认）/ `sha256` / `hmac-sha256` |
| `authEncoding` | 否 | string | 签名输出：`hex`（默认）/ `base64` |
| `scoreEncoding` | 否 | string | `plain`（默认）/ `base64` / `aes-128-ctr` / `aes-128-cbc` / `aes-256-ctr` / `aes-256-cbc` / `aes-128-ecb` / `aes-256-ecb` |
| `scorePrefix` | 否 | string | 谱面载荷前缀，如 `v1:`；空时编码模式会自动尝试剥 `v1:` / `v2:` |
| `scoreKey` | 否 | string | AES 密钥；空则回退到 `key` |
| `scoreAllowPlain` | 否 | bool | AES 解不开时再按明文 JSON 试一次，兼容变体 |
| `retryCount` / `retryDelayMs` / `retryBackoff` | 否 | int/long/string | 429/5xx 重试次数、基础等待和 `fixed` / `linear` / `quadratic` 退避 |
| `forbiddenHint` | 否 | string | HTTP 403 的业务提示，例如密钥变更 |
| `clientVersion` | 否 | string | 参与签名/请求头的客户端版本，可通过 `{clientVersion}` 使用 |
| `scoreKeyEncoding` / `scoreIvEncoding` | 否 | string | `utf8`（默认）/ `hex` / `base64` |
| `scoreIv` | 否 | string | 固定 IV；`scoreIvMode=fixed` 时必填 |
| `scoreIvMode` | 否 | string | `prefix`（默认，密文前 N 字节）/ `fixed` / `none`（全 0） |
| `scoreIvLength` | 否 | int | 前缀 IV 长度，默认 16，范围 1–32 |
| `scoreCharset` | 否 | string | 解密后的文本编码：`utf8`（默认）/ `auto`（自动识别 UTF-8 / UTF-16LE / UTF-16BE）/ `utf16le` / `utf16be` / `gbk` |

TLS / 证书不是 manifest 字段：自签 CA 和客户端证书可以由插件 zip 的 `tls/` 目录携带，也可以安装后在对应插件的「TLS」里单独导入，都不会写进 `cloud-plugin.json`。

### 请求模板变量

`indexPath`、`songPath`、`searchPath`、`headers`、`indexHeaders`、`songHeaders`、`searchHeaders`、`indexParams`、`songParams`、`searchParams`、`indexBody`、`songBody`、`searchBody`、`authTemplate` 和分请求签名模板都支持下列变量：

| 变量 | 含义 |
|---|---|
| `{name}` | 曲名原始值（列表里带 `#id` 时也包含） |
| `{nameOnly}` | 去掉扩展名和尾部 `#id` 的曲名 |
| `{id}` | 从曲名提取的 id；提取规则由 `idPattern` 决定 |
| `{key}` | `key` 字段 |
| `{timestamp}` / `{timestampMs}` | 当前毫秒时间戳 |
| `{timestampSec}` | 当前秒级时间戳 |
| `{nonce}` | 16 位小写字母/数字随机串 |
| `{uuid}` | 随机 UUID |
| `{keyword}` / `{query}` | 搜索关键词；只在搜索请求里有值 |
| `{path}` / `{method}` | 当前请求路径 / 方法 |
| `{signature}` | 计算后的签名值，只能在 `authValueTemplate`、header、body、query 里用 |

签名先于其他字段最后一次替换：所以可以把 `authTemplate` 写成 `md5("{name}{timestamp}{nonce}{key}")` 的形式（这里只是示意，实际不写 `md5()` 函数），再用 `authValueTemplate: "Bearer {signature}"` 加前缀。

**分请求配置**：`searchHeaders` / `searchParams` / `searchMethod` / `searchBody` / `searchContentType` / `searchListPath` 只影响搜索；索引和取谱仍分别用 `index*` / `song*`。`indexHeaders`、`songHeaders` 的值也会做变量替换，方便把 `{timestamp}`、`{nonce}` 放进自定义头。

**分页**：声明 `indexPageParam`（例如 `page`）后，通用引擎按 `indexStartPage` 发首屏，云曲库 tab 的「加载更多」会递增页码，并用 `indexLimitParam`（若声明）携带 `indexPageSize`。没有声明 `indexPageParam` 的旧插件行为不变。

### 默认路径

| api | 索引 | 取谱 |
|---|---|---|
| 旧官方包 A | `/api/list` | `/api/song` |
| 旧官方包 B | `/api/list` | `/api/song` |
| 旧官方包 C | `/api/v1/list`（分页） | `/api/v1/song`（实际请求 `{songPath}/{id}/score`）|
| `http` | 必须自己填写 | 必须自己填写 |
| 其它自定义 `api` | 必须自己填写 | 必须自己填写 |

`base` 不允许带路径是为了避免 `https://host/prefix` 与 `indexPath` 拼接时出现歧义；需要反向代理时，用一个独立域名，或者把路径写进 `indexPath` / `songPath`。默认只接受 HTTPS；确实要连可信内网/自建 HTTP 服务时，在「设置 → 云曲库 → 允许 HTTP 插件」显式打开开关。

---

## 4. 适配器说明

这些插件都遵循同一条原则：**请求长成来源 App 的样子**——UA、`Accept`、语言、客户端版本头都按 App 自己的值发，
manifest 的 `userAgent` / `headers` 可以再覆盖。签名与加密同理，不要“看起来能通就行”。

### 4.1 案例 A：匿名只读 GET

索引：

```http
GET {base}/api/list
```

```json
{"code":1,"msg":"success","data":["曲名.txt","另一首.txt"]}
```

应用只保留以 `.txt` 结尾的条目，去重并排序。

请求指纹（与来源 App 一致）：`User-Agent: SourceApp/1.0`、`Accept: application/json`、`Accept-Encoding: identity`；
App 自己还会发 `Connection: close`，但 `HttpURLConnection` 会忽略这条受限头，插件里不用管。

取谱：

```http
GET {base}/api/song?name=<URL 编码的完整文件名>
```

```json
{"code":200,"js":"[{\"name\":\"…\",\"bpm\":200,\"songNotes\":[{\"time\":0,\"key\":\"1Key7\"}]}]"}
```

应用读取 `js` 字段，校验 `songNotes` 非空后写入本地。

### 4.2 案例 B：索引与取谱用不同的头

索引（匿名）：

```http
GET {base}/api/list
```

响应是裸 JSON 字符串数组：

```json
["a.txt", "b.txt"]
```

请求指纹：案例 B 是个 Auto.js 脚本 App，**索引和取谱用的头不一样**——

- 索引 `/api/list`：索引脚本里走裸 `http.get(url, {timeout})`，UA 是运行时默认的 `okhttp/3.x`，无自定义头；
- 取谱 `/api/song`：几个取谱脚本里都显式写了
  `User-Agent: MyAppUserAgent` + `X-APP-SIGNATURE: your-app-signature`（这俩是 App 自带的假鉴权头，服务端不校验）。

一个 manifest 只有一个 `userAgent`，所以现在按**取谱那一份**配（更“敏感”的那个请求），索引侧只是 UA 略有差异。
要两边都完全一致，得给插件加 `songHeaders` 之类的分请求头字段。

取谱需要签名：

```
timestamp = 当前毫秒时间戳
nonce     = 16 位小写字母/数字随机串
signature = md5(文件名 + key + timestamp + nonce)
```

```http
GET {base}/api/song?name=<文件名>&signature=<sig>&timestamp=<ts>&nonce=<nonce>
User-Agent: <manifest.userAgent>
X-APP-SIGNATURE: your-app-signature
```

服务端返回 `[{...}]`；应用取数组第一个对象，校验 `songNotes` 非空。案例 B 约一成条目是**空占位**（只有名字/作者），这类会返回错误，不会写入空文件。

> 案例 B 的现役域名可能更换；`base` 是插件参数，域名变化时安装一个新插件包即可，不需要发版应用。签名密钥变化时用应用里的「更新密钥」，不用重新打包插件。

### 4.3 案例 C：签名 + 密文谱面

案例 C 和另外两个案例不同：**索引和取谱都要签名**，谱面还是密文。

索引（分页，`limit` 最大 200）：

```http
GET {base}/api/v1/list?page=1&limit=200
```

```json
{"code":200,"message":"success","data":[{"id":19996,"music_name":"示例曲名","music_author":"示例作者"}],
 "pagination":{"totalRecords":38566,"totalPages":193}}
```

应用首屏只翻 `indexPages` 页（默认 2 页 × 每页 200 = 400 首，避免一开 tab 就发几百个请求）；
云曲库 tab 底部有「加载更多」，每次再翻 1 页（200 首），可以一直翻到全库。
每页参数用 `limit=200`，不是 `pageSize`（服务端会静默忽略 `pageSize`，回 20 首）。
列表项写成 `曲名 #id.txt`，`#id` 只用于回查谱面，落盘时不会进文件名。
**列表项必须保留 `#id`**：取谱函数没有跨调用状态，漏掉就会报「曲目名里没有 id」而无法下载。

搜索也走服务端，不是只过滤已加载的 400 首：

```http
GET {base}/api/v1/list?obscure_search=<关键词>&page=1&limit=200
```

关键词会模糊匹配曲名/作者；客户端搜索框非空时调用该接口，返回的列表项同样带 `#id`。
搜索请求和索引请求使用同一套签名、头和 `limit=200` 限制；结果超过 200 时界面会显示「加载更多搜索结果」，继续用 `page=2`、`page=3` 翻页。
`sort` / `rec_mode` 这类参数传了也不改变结果，适配器不发送；服务端的热词、歌单、用户搜索是另外几种端点，不要和曲库搜索混用。

取谱：

```http
GET {base}/api/v1/song/{id}/score
```

```json
{"code":200,"message":"success","data":"v1:<base64>"}
```

解密：

```
raw   = base64(data[3:])
iv    = raw[0..16]; ct = raw[16..]
plain = AES-128-CTR(key = 内置 SCORE_KEY, iv).decrypt(ct)
```

请求签名（每个请求都要，否则 `401 签名无效`）：

```
canonical = "GET&" + path + "&" + query(按 name 升序拼 k=v) + "&" + "" +
            "&" + timestamp秒 + "&" + nonce + "&" + integrity + "&" + "<appVer>"
signature = hex(HMAC-SHA256(key, canonical))
```

请求头：

```http
X-Auth-Signature: <hex>
X-Auth-Timestamp: <秒>
X-Auth-Nonce:     <32 位 hex，UUID 去掉横线>
X-Client-Version: <appVer>
X-App-Integrity:  <integrity>
```

另外来源 App 的通用头拦截器还会加这些，插件要一起发（否则指纹对不上）：

```http
User-Agent: okhttp/4.x
Accept: */*
Accept-Language: zh-CN
X-Client-Type: android
X-Client-Version-Code: <versionCode>
X-Device-Name: <Build.MODEL>
```

`X-Device-Name` 没法写死（同一插件装到不同机型），建议适配器直接用 `android.os.Build.MODEL`。

- `key` / `integrity` 由 manifest 提供，留空用适配器内置默认值；`key` 变化时在插件页「更新密钥」
- 服务端对速率敏感：>2~3 QPS 就 `429 请求过于频繁`，适配器翻页间会稍作等待，并对 429 做两次指数退避
- 谱面校验失败（`songNotes` 为空/不是 JSON）与其它适配器一致，不落盘

兼容变体（尽量不要求服务端完全同构）：

- 索引数组接受 `data` / `list` / `records` / `rows` / `songs` / `items` 等常见包装，也接受根数组；
- 曲目 id 接受 `id` / `music_id` / `musicId` / `song_id` / `sheet_id`，曲名接受 `music_name` / `name` / `title` / `song_name`；
- 取谱响应接受 `data` / `score` / `content` / `sheet` / `payload` 等字段；
- 谱面载荷接受 `v1:` / `v2:` + base64(iv‖AES-CTR)、裸 base64、或直接明文 JSON；
- 取谱路径可用 manifest 的 `songPath` 写 `{id}` 占位符；不写占位符时自动请求 `{songPath}/{id}/score`。

这些兼容只覆盖“同一套协议的不同字段/包装”，不改变 HMAC 算法、客户端版本和 AES 密钥。

### 4.4 通用引擎（不再有单独适配器）

所有 `api` 值都走同一套声明式通用引擎；`api` 只用于标识插件身份和兼容旧配置，不参与适配器选择。官方旧包保留它们的历史标识，新插件可写 `http` 或自定义唯一名。插件自己决定用哪些可选参数，未填的保持默认，不会影响旧插件。

通用引擎支持：

- GET / POST（`indexMethod` / `songMethod`）
- 索引、取谱、搜索各自的路径
- query 参数：`extraParams`、`indexParams`、`songParams`
- POST body：`indexBody` / `songBody`，支持 `{name}`、`{nameOnly}`、`{id}`、`{key}`、`{timestamp}`、`{nonce}`
- 响应 JSON 点路径：`indexListPath` / `songField`
- 索引元素是对象时：`indexNameField` / `indexIdField`
- 服务端搜索：`searchParam` / `searchPath` / `searchPageParam` / `searchLimitParam`
- 签名：`authTemplate` + `authAlgorithm`（md5 / sha256 / hmac-sha256）+ `authEncoding`（hex / base64）
- 谱面编码：`plain` / `base64` / AES-128/256 CTR/CBC/ECB
- 每个请求的头、超时、重定向、空格编码

> 安全边界不变：zip 只读取 `cloud-plugin.json` 和固定路径的 `tls/ca.pem` / `tls/client.p12`，不执行任何代码；通用引擎只发声明过的请求。

#### 示例一：不加密、GET、对象数组

```json
{
  "id": "mycloud",
  "name": "我的云曲库",
  "api": "mycloud",
  "base": "https://cloud.example.com",
  "indexPath": "/api/list",
  "indexListPath": "data.list",
  "indexNameField": "name",
  "indexIdField": "id",
  "songPath": "/api/song/{id}",
  "songField": "data.content",
  "scoreEncoding": "plain"
}
```

列表项会显示成 `曲名 #id`；取谱时 `{id}` 替换为 id，`{name}` 替换完整列表名，`{nameOnly}` 替换剥掉 `.txt` / `#id` 的曲名。

#### 示例二：AES-128-CTR、`v1:` 前缀、IV 在载荷前 16 字节

```json
{
  "id": "encrypted-cloud",
  "name": "加密云曲库",
  "api": "encrypted",
  "base": "https://cloud.example.com",
  "indexPath": "/api/songs",
  "indexListPath": "data",
  "songPath": "/api/songs/{id}/score",
  "songField": "data",
  "scoreEncoding": "aes-128-ctr",
  "scorePrefix": "v1:",
  "scoreKey": "<16 字节密钥，utf8/hex/base64 均可>",
  "scoreKeyEncoding": "utf8",
  "scoreIvMode": "prefix",
  "scoreIvLength": 16
}
```

不加密就把 `scoreEncoding` 设为 `plain`（默认）或 `none`；只做 base64 就设 `base64`。
固定 IV 用 `scoreIvMode: "fixed"` + `scoreIv`；全零 IV 用 `none`。
CBC 用 `aes-128-cbc` / `aes-256-cbc`，自动 PKCS#5 填充。

ECB 用 `aes-128-ecb` / `aes-256-ecb`，没有 IV，自动 PKCS#5 填充；适合固定密钥类接口。
解密后的文本可能不是 UTF-8（同一曲库里 UTF-8 和 UTF-16LE 混放），把 `scoreCharset` 设为 `auto` 即可：宿主会跳过损坏的 BOM/替换字符，定位到 JSON 的 `{` / `[` 后再判断 UTF-16LE / UTF-16BE / UTF-8。

#### 示例三：AES-ECB + 自动字符集（固定密钥类接口）

```json
{
  "id": "demo-d-like",
  "name": "示例曲库 D",
  "api": "customcloud",
  "base": "https://cloud.example.com",
  "indexPath": "/api/list",
  "indexListPath": "data",
  "songPath": "/api/song?name={name}",
  "songField": "js",
  "scoreEncoding": "aes-128-ecb",
  "scoreKey": "<插件自己的 AES 密钥>",
  "scoreKeyEncoding": "utf8",
  "scoreCharset": "auto"
}
```

宿主不保存任何固定密钥或算法；`scoreEncoding` / `scoreKey` / `scoreKeyEncoding` / `scoreCharset` 全部由插件 manifest 决定。ECB 模式不需要 `scoreIv`；CBC/CTR 才使用 IV 相关字段。

#### 示例四：POST + 签名 + 服务端搜索

```json
{
  "id": "post-cloud",
  "name": "POST 云曲库",
  "api": "postcloud",
  "base": "https://cloud.example.com",
  "indexMethod": "POST",
  "indexPath": "/api/list",
  "indexBody": "page=1&size=200",
  "indexContentType": "application/x-www-form-urlencoded",
  "indexListPath": "data",
  "songMethod": "POST",
  "songPath": "/api/song",
  "songBody": "id={id}&name={nameOnly}",
  "songContentType": "application/x-www-form-urlencoded",
  "songField": "data.content",
  "searchParam": "keyword",
  "searchPath": "/api/search",
  "authTemplate": "{nameOnly}{key}{timestamp}{nonce}",
  "authAlgorithm": "hmac-sha256",
  "authEncoding": "hex",
  "authName": "sign",
  "authIn": "header"
}
```

#### 响应路径写法

`indexListPath`、`indexNameField`、`indexIdField`、`songField` 使用点路径：

| 路径 | 含义 |
|---|---|
| `""`（空） | 根节点 |
| `data` | 对象的 `data` 字段 |
| `data.list` | 嵌套字段 |
| `data.0.items` | 数组第 0 项里的 `items` |

- `indexListPath` 必须最终指向 JSON 数组；元素可以是字符串，也可以是对象（用 `indexNameField` / `indexIdField` 取字段）。
- `songField` 为空时，整个响应体作为谱面；字段为字符串时直接作为谱面文本；对象/数组会序列化后校验。
- 谱面最终必须包含非空 `songNotes`，否则不会落盘。

#### 请求规则

- `api` 不再有白名单；未知 `api` 自动走通用引擎，但必须声明 `indexPath` 和 `songPath`。
- `indexPath` / `songPath` / `searchPath` 必须是以 `/` 开头的路径，不能是完整 URL；`base` 默认是 HTTPS 域名，打开 HTTP 开关后也可以是 HTTP 域名。
- `headers` / `indexHeaders` / `songHeaders`、query 参数和 body 模板都支持占位符。
- `authTemplate` 默认只作用于单曲取谱；索引需要签名时用静态 `headers`，或给索引单独加头。
- `authAlgorithm` 默认 `md5`；`hmac-sha256` 使用 `key` 作为 HMAC 密钥。
- 不跟随重定向：3xx 会报错，避免把停放页/登录页当成成功响应；需要时把 `followRedirects` 设为 `true`。
- 连接超时 15 秒，读取超时 30 秒，单次响应上限 8 MB；都可通过 manifest 覆盖。
- `scoreEncoding` 只做**解码**，不会把密钥写进日志；`scoreKey` / `key` 本身仍只保存在本机插件配置里。

#### 名字解析器：`json`（默认）和 `stream`

- `json`：org.json 建树，兼容根数组、`data` / `list` 包裹、对象项、转义，默认就是它。
- `stream`：`JsonPull` 拉取式读取 + 只捞曲名，跳过对象/数组，顺手收集业务码和
  `pagination.totalRecords` 这类浅层标量；遇到嵌套数组、数组下标路径、语法错误会
  自动回退 `json`，结果和报错文案都不变。
- 两者输出逐条一致：同一份 22,550 条索引在 JVM 上 `stream=22550 org=22550 same=true`；
  真机两种取值都是 22,551 首。

实测（同一份 22,550 条、同一 JVM、3 轮）：

| 实现 | 分配量 | 解析耗时 |
|---|---|---|
| `stream` | 7.8 / 7.9 / 4.1 MB | 33 / 33 / 28 ms |
| `json` | 3.3 / 2.6 / 6.8 MB | 29 / 29 / 29 ms |

三家真实插件的索引都是纯字符串数组，org.json 建单层树的开销很小，流式反而多一次
`StringBuilder → String` 拷贝，真机 PSS 也没降（67.5MB → 70.7MB，基线约 52.5MB）。
所以 `stream` 只对**对象字段特别多、索引特别大**的服务器有意义；不写就是 `json`，
现有插件完全不用改。

#### 6 万条实测（2026-12-07）

自建库 `skyfire-cloud` 是 60,753 条对象索引（3,644,087 字节 / 3.48 MiB），插件声明 `indexParser: "stream"`：

| 项 | JVM 实测 |
|---|---:|
| `CloudNames.parse`（含去重） | 90–128 ms |
| 旧本地过滤 `contains(ignoreCase=true)` | 39–124 ms / 按键 |
| 折表 + `CloudSearch.filter` | **4–7 ms / 按键** |
| 缓存写 / 读+解析 | 19 ms / 39–41 ms |

结论：

- 6 万条级别 `stream` 和 `json` 都能接受，关键是把解析放在 IO 线程，不要在主线程建树；
- 列表过滤不要直接用 `contains(ignoreCase = true)` 扫全量；先折一次小写表再普通
  `contains`，结果一致、快一个数量级；
- 本地过滤只用于服务端搜索返回前的兜底；声明了 `searchParam` 的插件仍以服务端结果为准。


### 4.5 客户端保真要求（尽量像原 App）

目标是把服务端能看到的每一个字节都做成“这就是那个 App 发的”。**保真优先级**：
签名/加密 > 请求形状（方法、路径、参数名与顺序、编码）> 头（UA、客户端版本、语言）> 传输细节（超时、重定向、连接复用）> 本地存储格式。

**MUST**

1. **UA 用原 App 的值**，不要用宿主默认的 `SkyfireCloud/1.0`。同一 App 索引和取谱 UA 不同时，用 `indexHeaders` / `songHeaders` 分开写。
2. **请求方法一致**：原 App 用 GET 就别为了省事改 POST（反之亦然）。
3. **参数名、顺序、编码一致**：`spaceEncoding` 区分 `plus`（`URLEncoder`，案例 A）与 `percent`（`encodeURIComponent`，案例 B / C）。
4. **自定义头一致**：`X-Client-*`、`X-APP-SIGNATURE`、`Accept-Language`、`X-Device-Name` 这些都要带；原 App 不带的头（`X-Request-Id` 之类）不要自己加。
5. **时间戳/nonce 的形状一致**：单位（秒/毫秒）、位数、字符集（案例 B 16 位 `[a-z0-9]`、案例 C uuid4 去横线 32 位 hex）。
6. **版本类字段跟着 App 版本一起升级**：`X-Client-Version`、`X-Client-Version-Code`、`X-App-Integrity`（证书 MD5，换签名即变）。版本一改，签名 canonical 里的版本串也要改。
7. **速率不高于原 App**：案例 C 2 QPS 上限且翻页间隔 ≥350 ms；案例 B 串行；案例 A 串行。

**SHOULD**

8. **超时接近原 App**：案例 A 8000/8000 ms；案例 B 索引 5000 ms、取谱 3000 ms；案例 C 默认 10000 ms。
9. **重定向策略一致**：三个 App 都按失败处理，插件默认 `followRedirects=false`（避免把停放页当成功）。
10. **失败重试策略一致**：案例 B 失败后 `setTimeout(5 s)` 重来，案例 C 对 429 退避两次；别自作主张加重试次数。
11. **设备相关字段用真机值**：`X-Device-Name` = `Build.MODEL`、`Accept-Language` = `Locale` 主语言，不要写死一个“假机型”。
12. **落盘格式一致**：UTF-16LE + BOM + 单元素数组紧凑 JSON（见 §6），文件名保持 App 里的曲名。

**保真字段**（用来承载上面这些要求）

| 字段 | 类型 | 默认 | 说明 |
|---|---|---|---|
| `indexHeaders` | object | `{}` | 只作用于索引请求的头，覆盖 `headers` |
| `songHeaders` | object | `{}` | 只作用于取谱请求的头，覆盖 `headers` |
| `connectTimeoutMs` | int | 15000 | 连接超时 |
| `readTimeoutMs` | int | 30000 | 读取超时 |
| `followRedirects` | bool | false | 是否跟随 3xx |
| `spaceEncoding` | string | `percent` | `plus` = `URLEncoder` 风格（空格→`+`），`percent` = `encodeURIComponent` 风格 |

实现要点：`get()` 里按 `plugin.headers → kind 头 → 调用方头` 的顺序依次 `setRequestProperty`（后者覆盖前者），
并把 `follow` 默认值改成 `plugin.followRedirects`、超时读 `plugin.connectTimeoutMs / readTimeoutMs`。

**三个 App 的实测值**

| 项 | 案例 A | 案例 B | 案例 C |
|---|---|---|---|
| 方法 | GET | GET | GET |
| 索引 UA | `SourceApp/1.0` | `okhttp/3.x`（裸 `http.get` 默认） | `okhttp/4.x` |
| 取谱 UA | 同上 | `MyAppUserAgent` | 同上 |
| 额外头 | `Accept: application/json`、`Accept-Encoding: identity`（`Connection: close` 被 JDK 忽略） | 取谱带 `X-APP-SIGNATURE: your-app-signature`（服务端不校验） | `Accept: */*`、`Accept-Language`、`X-Client-Type: android`、`X-Client-Version-Code: <versionCode>`、`X-Device-Name` |
| 超时 | 8000/8000 ms | 5000 / 3000 ms | 10000 ms（默认） |
| 参数编码 | `URLEncoder`（`+`） | `encodeURIComponent`（`%20`） | `encodeURIComponent`（`%20`） |
| nonce | 无 | 16 位 `[a-z0-9]`，毫秒 ts | uuid4 去横线，秒 ts |
| 重试 | 无 | 失败 5 s 后重试 | 429 退避 2 次 |

**还有哪些没抓到真值（要更严格就补一次抓包）**

- 案例 A 取谱的真实方法/参数顺序（端点字符串是 `array-data 4` 混淆的，静态看不到；`?name=` 是我们验证出来的可用形态）
- 三个 App 的 `Accept-Encoding` / `Connection` 实际组合（JDK 侧受限，能设的只有 `Accept-Encoding`）
- TLS 指纹（cipher 顺序、ALPN）——`HttpURLConnection` 给不了，真要一致得换 OkHttp 并固定 cipher suite

补真值的办法：在 MuMu 上 hook `HttpURLConnection.setRequestProperty` / OkHttp `Interceptor`，把
`url + method + 全部请求头 + body` 打出来，一次性把表填满；这比继续读 smali 快。

### 4.6 错误表现

| 情况 | 应用侧表现 |
|---|---|
| HTTP 非 2xx | 列表/下载报错，显示状态码 |
| 案例 B HTTP 403 | 提示“鉴权密钥可能已变更，请更新密钥” |
| 案例 C HTTP 429 | 自动退避重试两次；仍失败则提示“请求过于频繁” |
| 案例 C 401 | 提示“签名无效”（`key` / `integrity` 不对，或设备时间偏差过大）；服务端可能 HTTP 200 但 JSON `code:401`，引擎也会识别。|
| 响应不是 JSON / 不是谱面 | 报“不是 JSON 谱面”或解析失败 |
| `songNotes` 为空 | 报“空占位谱”，不落盘 |
| 案例 B 3xx | 不跟随重定向，直接报错，避免拿到停放页假 200 |

请求超时：连接 15 s，读取 30 s；单次响应上限 8 MB。

---

## 5. 安装与更新

### 5.1 安装方式

两种都支持：

1. 把 `.zip` 放进：

   ```text
   /sdcard/Sky音乐/云曲库插件/
   ```

   打开应用「云曲库 → 管理插件」，在安装区点这个 zip 安装。

2. 在插件页点「从 zip 安装」，用系统文件选择器选任意位置的 zip。

安装成功后：

- manifest 写到 `filesDir/cloud_plugins/<id>.json`；
- 如果 zip 带 `tls/ca.pem`，CA 自动写入该插件的 TLS 目录；
- 如果 zip 带 `tls/client.p12`，安装完成后会弹窗要求写入 p12 口令，写入后才启用 mTLS；
- zip 本身留在插件目录，方便再次安装或分发。

安装前会先做一次**密钥探测**：用 manifest 里的 `key` 按「版本 → 索引 → 搜索 → 取谱」的顺序挑一个用到 `{key}` 的请求真实打一次；服务端判定密钥错误就直接报错，不写入配置。没写 `key`、或请求里根本没用到 `{key}` 的插件直接放行；网络不可达只标记「未验证」，不挡安装。

### 5.2 更新密钥

「云曲库 → 管理插件」每个插件下方有「密钥」按钮。

- 密钥只写入本机私有配置，不会写日志；
- 保存新密钥时同样会探测一次；通过后插件行后面显示「已验证」，否则显示「未验证」，可以留着稍后再试；
- 界面只保存密钥指纹前 16 位，用来判断有没有换过密钥，不落明文；
- 留空表示不带签名（只适用于不需要鉴权的接口）；
- 案例 B 返回 403 时优先检查密钥、时间戳和 nonce 拼接顺序；
- 更新密钥不需要重新安装插件。

### 5.3 卸载

「删除」只删除应用内的插件配置，不删除已经下载到 `Sky音乐/云曲库/` 的谱面，也不删除插件目录里的 zip。

---

## 6. 下载与存储规则

- 云端下载目录：

  ```text
  Sky音乐/云曲库/<plugin id>/
  ```

  与本地曲库 `Sky音乐/曲库/` 分开，不混入本地列表。

- 文件名：取云端曲名去掉扩展名，只保留字母、数字、中文、空格、`-`、`_`、`.`；其它字符替换为 `_`，最长 80 字符，统一补 `.txt`。
- 同名同插件的文件已存在时**直接复用**：不再请求、不生成 `(2)` 副本，也不覆盖用户可能手改过的版本。
- 文件格式：UTF-16LE + BOM，内容为 Sky Studio 兼容 JSON；由应用解析后进入预览或播放。
- 云端收藏按插件单独保存，不写入本地曲库收藏，也不参与本地曲库扫描。

---

## 7. 安全与隐私要求

### 应用侧

- 只有总开关打开后才显示云曲库入口和发起请求；
- 开启总开关必须经过联网/插件安全提示；
- 插件只支持声明式配置，不执行 JS/APK/so/脚本；
- `base` 默认强制 HTTPS；只有用户显式打开「允许 HTTP 插件」后才接受 HTTP，并提示流量不加密；
- 自签 TLS 按插件独立配置：CA / `client.p12` 只存在该插件的私有目录，不写系统证书库；
- 索引版本缓存保存在 `filesDir/cloud_plugins/cache/<id>.json`，只有声明了 `indexVersionPath` 的插件才使用；版本相同直接读本地；
- 安装插件、更新密钥时会向插件声明的服务器发一次真实请求做密钥探测，被拒就不保存；
- 响应带 `Content-Encoding: gzip` 时客户端自动解压，插件不需要自己处理；
- 插件 zip 的证书文件有固定路径和大小上限，客户端证书写入前必须通过 p12 口令校验；
- manifest 只读取 `cloud-plugin.json`，不把 zip 解压到任意路径；
- 不把 `key` 写入日志或界面截图以外的持久明文位置（仅本地私有 prefs）。

### 插件作者侧

- 不要把密钥硬编码进公开仓库；推荐通过插件页分发或让用户填写；
- 只在 `base` 中声明你自己控制或明确获授权的服务器；
- 不要声明无关路径、跟踪参数或第三方跳转域名；
- 如果服务端更换域名/密钥，发布新插件包或在应用内更新密钥，并明确通知用户；
- 自签插件可以把 CA / 客户端证书放在 `tls/` 下，方便一步安装；不要把 CA 私钥、服务器私钥打进 zip；
- 云端谱面可能包含版权内容，插件作者应自行确认分发/下载的授权范围。

---

## 8. 兼容与限制

- 所有 `api` 都走同一套声明式通用引擎；`api` 是身份/兼容标签，不是传输协议。早期的几个官方插件读取时会补齐兼容字段。
- 自定义 `api` 必须声明 `indexPath` 和 `songPath`，否则安装失败；声明后无需改应用即可接入。
- 通用引擎支持 GET/POST、`indexParams` / `songParams`、`indexBody` / `songBody`、对象数组映射、服务端搜索、md5/sha256/hmac-sha256 签名，以及 plain/base64/AES-CTR/CBC/ECB 谱面解码和 `scoreCharset` 文本编码。
- 案例 C 的索引是分页接口，首屏默认 400 首（2 页 × 200）；云曲库 tab 有「加载更多」，每次追加 200 首，直到全库 38,566 首（193 页）。`indexPages` 控制首屏页数，不限制后续加载。
- 案例 C 搜索框非空时走服务端 `obscure_search`，不局限于已加载页；每页最多 200 首，结果可以直接下载；超过 200 首时用「加载更多搜索结果」继续翻页。
- `indexHeaders` / `songHeaders` / `connectTimeoutMs` / `readTimeoutMs` / `followRedirects` / `spaceEncoding` 全部可选，
  缺省时保持原行为；旧插件不用改。
- 通用引擎的 `authTemplate` 默认只覆盖单曲取谱；索引需要鉴权时用静态 `headers`，或把签名参数写进 `indexParams`。
- 不支持自动更新插件；重新安装同 `id` 的 zip 会覆盖配置。
- 索引是客户端内存列表；支持 `searchParam` 的通用插件和服务端搜索的案例 C 会走服务器搜索，其它插件仍在已加载列表里本地过滤。
- 云曲库收藏单独存储，不上传本地谱面、不读取本地曲库内容；插件声明的云端收藏默认只读，声明 `favoritesSync` 后才会写回。
- 悬浮面板的云曲库分类按已安装插件数量展示；插件很多时 chip 会横向滚动。

后续新增云曲库的优先级：

1. 能用通用引擎描述 → 直接发新 zip，不用改应用；
2. 优先扩展 manifest 字段（例如新的签名变量、响应码/分页字段）；确实无法声明时再改通用引擎，不再为单个曲库写适配器。

---

## 9. 示例插件

仓库内提供可直接安装的示例：

| 示例 | 说明 |
|---|---|
| 匿名接口 | 适合验证安装/列表/下载 |
| 带示例签名密钥 | 适合验证密钥更新和 403 处理 |
| HMAC 签名 + 密文谱面 | 验证通用签名引擎、AES-CTR 和 429 退避 |
| 明文 HTTP + AES-ECB | 验证 `aes-128-ecb`、`scoreCharset: auto` 和全量索引 |
| 通用 `http` 示例 | 只靠 manifest 接入，验证“不发版接新云曲库” |

具体文件名和清单见仓库 `plugins/` 目录；示例包只是格式参考，指向的服务器可能随时失效。

插件管理页会明确显示连接协议：`HTTPS` 或 `HTTP`（打开「允许 HTTP 插件」后才会出现后者）。`api` 名称只标识插件，不决定协议。

安装后：

1. 设置 → 云曲库 → 打开总开关并确认联网提示；
2. 插件页安装 zip；如果 zip 没带证书，自签服务器再到「TLS」里导入该插件的 CA（服务端要求 mTLS 时再加 `client.p12`）；
3. 主界面底栏出现「云曲库」tab，按插件名切换分类；
4. 点一首云端曲：主界面进入预览；悬浮面板下载后进入暂停预览，由用户点播放；
5. 已下载过的同名曲会从 `Sky音乐/云曲库/<id>/` 复用，不重复下载。

---

## 10. 插件作者自检清单

- [ ] 先用 App「导出插件模板」起稿，装好后点「自检」；**错误必须为 0**，注意项逐条确认
- [ ] `indexPageParam` 为空时，不要再声明 `indexPages>1` / `indexLimitParam`
- [ ] `searchParam` 为空时，`search*` 字段不会工作；`favoritesPath` 为空时，`favorites*` 字段不会工作
- [ ] `songIdParam` 和 `indexIdField` / `{id}` 至少有一条链路真正把 id 传给取谱
- [ ] 签名/body/header 模板里没有 `{foo}` 这类未定义占位符
- [ ] zip 根部有且只有一个有效的 `cloud-plugin.json`
- [ ] `api` 是插件身份/兼容标签；官方包保留 `legacy-a`/`legacy-b`/`legacy-c`，新插件可用 `http` 或自定义名，不按它分派引擎
- [ ] `base` 是 HTTPS（或已明确允许的 HTTP）、无路径、无末尾多余字符
- [ ] 所有插件都填写了 `indexPath` / `songPath`，且都以 `/` 开头（官方旧包由兼容默认值补齐）
- [ ] `indexListPath` 能取到数组；对象元素用 `indexNameField` / `indexIdField` 取到曲名和 id
- [ ] `songField` 能取到谱面；POST 插件检查了 `indexMethod` / `songMethod` 和 body
- [ ] 带签名时 `authTemplate` 的顺序和服务器一致，`authAlgorithm` / `authEncoding` / `authIn` / `authName` 正确
- [ ] 加密谱面正确设置 `scoreEncoding`、`scorePrefix`、`scoreKeyEncoding`、`scoreIvMode`、`scoreCharset`
- [ ] 不加密时 `scoreEncoding` 保持 `plain`，不要多解一层
- [ ] 索引接口返回预期的曲名；不再强制 `.txt` 后缀
- [ ] 取谱接口能返回非空 `songNotes`
- [ ] 案例 B签名顺序是 `name + key + timestamp + nonce`
- [ ] 案例 B域名不会 302 到停放页
- [ ] 案例 C `key` / `integrity` 与当前 App 版本匹配，`indexPages` 按需要设置（默认首屏 400 首，可点「加载更多」继续）
- [ ] 声明了业务码校验时，`codeMessageField` 能取到服务端的错误文案（默认 `message,msg`）
- [ ] 密钥能在安装时通过探测（版本 / 索引 / 搜索 / 取谱任一用到 `{key}` 的接口返回正常）
- [ ] `userAgent` 是原 App 的 UA，不是宿主默认值；索引与取谱 UA 不同时用 `indexHeaders` / `songHeaders`
- [ ] `spaceEncoding` 与原 App 的编码函数一致（案例 A `plus`，案例 B/案例 C `percent`）
- [ ] 超时 / 重定向 / 重试策略照抄原 App，不自作主张
- [ ] 设备相关头（`X-Device-Name`、`Accept-Language`）取真机值
- [ ] 不把密钥写进仓库/日志
- [ ] 在关闭总开关时确认应用不发起网络请求
- [ ] 在 `Sky音乐/云曲库/<id>/` 下验证同名文件不会被重复下载
