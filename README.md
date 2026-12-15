# 智库问答（CorpKB）

> 仓库地址：https://github.com/zhongjunbin2005/docqa

基于 RAG 的企业知识库问答系统。管理员上传公司制度文档，系统自动切分、向量化并持久化；员工登录后提问，系统**只在本人所属部门可见的资料范围内**检索，把相关片段拼进提示词交给大模型，让它"看着资料回答"，资料里没有就明确说没有，而不是凭空编造。

一句话概括业务闭环：**上传制度 → 切分向量化入库 → 员工登录提问 → 部门内检索 → 引用资料作答**。

---

## 一、技术栈

| 层次 | 选型 |
|---|---|
| 语言 / 框架 | JDK 21、Spring Boot 3.5.15 |
| AI 框架 | Spring AI 1.0.9 |
| 对话模型 | Qwen/Qwen2.5-7B-Instruct |
| 向量模型 | BAAI/bge-m3（1024 维） |
| 持久层 | MySQL 8、MyBatis-Plus 3.5.7（Spring Boot 3 专用 starter） |
| 缓存 | Redis（StringRedisTemplate） |
| 其他 | Lombok、Jackson、WebFlux（SSE 流式） |

应用端口 `8082`。

---

## 二、核心链路

### 2.1 准备资料（上传阶段）

```
POST /document/upload（请求体为文档原文）
   ↓ 从 ThreadLocal 取当前登录用户的部门
按 200 字切分成片段
   ↓ 每个片段调 Embedding 模型转成 1024 维向量
文档记录 + 片段记录写入 MySQL
   ↓ 向量以 JSON 字符串存入 TEXT 字段（float[] → JSON）
返回切分出的片段数
```

向量**提前算好存起来**，避免每次提问都重新计算全部片段。

### 2.2 问答阶段（RAG）

```
GET /ask?q=问题&sessionId=会话
   ↓ 先查 Redis 缓存：key = kb:answer:{部门}:{问题}，命中直接返回
未命中 → 把问题转成向量
   ↓ 只取本部门文档的片段（先查文档 id，再按 id 查片段）
逐片段算余弦相似度，排序取 Top 3（门槛 0.3）
   ↓ 拼提示词：RAG 指令 + 资料 + 问题
带上该会话的历史消息一起发给对话模型
   ↓ 回答返回
写入 Redis 缓存（TTL 1 小时）+ 存入会话记忆
```

提示词里明确要求"**资料里没有就说'资料中没有相关信息'，不要编造**"，这是抑制幻觉的关键。

### 2.3 演进过程

| 阶段 | 能力 |
|---|---|
| V1 | 用 Spring AI 的 `ChatClient` 打通 Java 与大模型的对话 |
| V2 | 文档切分 + 关键词检索 + 提示词约束 + 抑制幻觉 |
| V3 | 改用 Embedding + 余弦相似度做**语义检索**，从"字面匹配"升级到"意思匹配" |
| 增强 | 多轮对话（sessionId 隔离）、SSE 流式输出、MySQL 持久化、索引优化、Redis 缓存、Token 鉴权、部门数据隔离 |

V3 的语义检索效果：资料里只有"自行车""骑行"，问"**踩脚踏的车**代步，公司给钱吗？"依然能检索到正确片段——关键词检索做不到这一点。

---

## 三、工程设计与面试要点

### 3.1 数据库设计

| 表 | 作用 | 索引 |
|---|---|---|
| `kb_document` | 文档（标题、部门、原文） | `idx_dept(dept)` |
| `kb_chunk` | 片段（所属文档 id、序号、文字、向量 JSON） | `idx_document(document_id)` |
| `kb_user` | 用户（用户名、密码、部门） | `uk_username(username)` 唯一索引 |

片段表没有部门字段，因此**部门过滤走两次查询**：先按 `dept` 查出本部门的文档 id 列表，再用 `in(document_id)` 取片段。

### 3.2 MySQL 索引优化（实测）

造 5000 行文档数据，`explain` 对比：

| 查询 | type | 预估扫描行数 |
|---|---|---|
| `WHERE dept='HR'`（走 `idx_dept`） | `ref` | 1666 |
| 强制 `IGNORE INDEX(idx_dept)` | `ALL`（全表扫描） | 5000 |

给高频过滤字段建索引后，从全表扫描变成索引查找。

### 3.3 Token 鉴权

```
登录：用户名密码校验 → 生成 32 位 token
      → Redis: login:token:{token} = 部门，TTL 2 小时 → 返回 token
鉴权：拦截器读 authorization 请求头 → Redis 查到部门
      → 放进 ThreadLocal（UserContext）→ 放行
      查不到 → 401
```

仅 `/user/login` 放行，其余接口全部拦截。Service 层通过 `UserContext` 随时拿到"现在是谁、哪个部门"，无需层层传参。

### 3.4 部门数据隔离

- **上传时**：从 ThreadLocal 取部门，给文档打标
- **查询时**：只查本部门文档的片段

实测：HR 用户上传"年假十五天"的机密制度后，TECH 用户读片段列表返回空 `[]`，问答也答不出该内容（"资料中没有相关信息"）——**列表和问答两条路都隔离**。

### 3.5 Redis 缓存热门问答

- **key 必须带部门维度**：`kb:answer:{dept}:{question}`。若只用问题本身做 key，A 部门问过的答案会被 B 部门直接命中，**数据隔离就被缓存绕过了**。
- TTL 1 小时，避免文档更新后长期吐旧答案。
- 实测：同一问题首次走模型 **0.699 秒**，再次问命中缓存 **0.0038 秒**（约 180 倍）；清掉缓存后回升到 4.36 秒，再问又回到 0.0033 秒。

### 3.6 多轮对话与流式输出

- `ChatSessionService` 用 `ConcurrentHashMap` 按 `sessionId` 存历史消息，提问时通过 `messages(history)` 一起带给模型。实测第 2 轮只问"它性格怎么样？"，模型能结合第 1 轮准确答出"布偶猫性格温顺"。
- **RAG 检索到的资料只放在当前这一轮**，不写进历史，避免过时资料污染后续对话。
- `/ask/stream` 用 `.stream().content()` 返回 `Flux<String>`，声明 `text/event-stream`，实现打字机效果。流式下用 `doOnNext` 累积、`doOnComplete` 才把完整回答存入会话——**不能来一块存一块**，否则记忆里全是半成品。

### 3.7 持久化

早期版本片段存在内存 `List` 中，服务重启即丢。改为 MySQL 后，文档、片段、向量全部落库；`float[]` 以 JSON 存 TEXT，读出时反序列化。**实测重启后无需重新上传，片段可查、问答正常**——这是从 demo 到工程的分水岭。

---

## 四、接口清单

除 `/user/login` 外，所有接口都需要在请求头带 `authorization: {token}`。

| 方法 | 路径 | 参数 | 说明 |
|---|---|---|---|
| POST | `/user/login` | `username`、`password` | 登录，返回 32 位 token |
| POST | `/document/upload` | 请求体 `text/plain` 文档原文 | 切分、向量化、入库，返回片段数 |
| GET | `/document/chunks` | — | 查看本部门已切分的片段 |
| GET | `/chat` | `q` | 不检索资料，直接与模型对话 |
| GET | `/ask` | `q`、`sessionId`（可选，默认 `default`） | RAG 问答 |
| GET | `/ask/stream` | `q`、`sessionId` | SSE 流式问答 |
| GET | `/ask/clear` | `sessionId` | 清空该会话的历史消息 |

测试账号：`alice / 123456`（HR 部门）、`bob / 123456`（TECH 部门）。

---

## 五、本地启动

### 5.1 环境准备

- JDK 21、Maven
- MySQL 8（端口 3306）、Redis（端口 6379）
- 一个可用的对话 + 向量模型 API Key

### 5.2 建库建表

执行 `src/main/resources/db/schema.sql`，会创建 `zhiku` 库及三张表。再插入测试用户：

```sql
INSERT INTO kb_user (username, password, dept) VALUES
('alice', '123456', 'HR'),
('bob', '123456', 'TECH');
```

### 5.3 配置密钥

`application.yaml` 中密钥与数据库密码均使用环境变量占位，不硬编码：

```yaml
spring:
  datasource:
    password: ${DB_PASSWORD:your_db_password}
  ai:
    openai:
      api-key: ${SILICONFLOW_API_KEY:your_api_key_here}
```

启动前设置环境变量（或在 IDEA 的 Run Configuration 中配置）：

```bash
export DB_PASSWORD=你的数据库密码
export SILICONFLOW_API_KEY=你的APIKey
```

也可在 `application.yaml` 里临时填入本地值，但**不要提交到公开仓库**。

### 5.4 启动与验证

```bash
mvn spring-boot:run
```

启动顺序：MySQL → Redis → 应用。

```bash
# 1. 登录拿 token
TOKEN=$(curl -s -X POST http://localhost:8082/user/login -d "username=alice&password=123456")

# 2. 上传文档
curl -s -X POST http://localhost:8082/document/upload \
  -H "Content-Type: text/plain" -H "authorization: $TOKEN" \
  --data-binary "公司年假制度：正式员工每年有五天带薪年假，需提前三天申请。"

# 3. 提问
curl -s -G http://localhost:8082/ask \
  --data-urlencode "q=年假有多少天？怎么申请？" -H "authorization: $TOKEN"
```

返回类似：`正式员工每年有五天带薪年假，需提前三天在系统申请。`

---

## 六、实测结果汇总

| 验证项 | 结果 |
|---|---|
| 无 token 访问 | 401，拦截器生效 |
| 部门隔离（列表） | TECH 用户读 HR 文档返回 `[]` |
| 部门隔离（问答） | TECH 用户问 HR 专属问题答"资料中没有相关信息" |
| 语义检索 | "踩脚踏的车"能匹配到资料里的"自行车" |
| 抑制幻觉 | 资料外的问题明确拒绝编造 |
| 多轮对话 | "它"能正确指代上一轮的"布偶猫" |
| SSE 流式 | 逐块输出，单次回答约 19 个数据块 |
| 持久化 | 重启后片段可查、问答正常 |
| 索引优化 | `type` 从 `ALL`→`ref`，扫描 5000→1666 行 |
| 缓存命中 | 0.699s → 0.0038s（约 180 倍） |

---

## 七、已知局限与后续演进

诚实列出，便于面试讨论：

1. **上传会清空已有文档**：`upload()` 中的 `delete(null)` 是单文档 demo 阶段的简化，多部门场景下应改为"只删本部门的旧文档"。
2. **按固定字数硬切**：可能把一句话从中间劈开，生产环境应按段落/句号切分并保留重叠窗口。
3. **会话存内存**：重启后多轮对话历史丢失，应迁移到 Redis 并设置 TTL。
4. **向量存 TEXT**：用 JSON 字符串存 1024 维向量是简化做法，生产环境应换专用向量库，并考虑多路召回（关键词 + 向量）与 RRF 融合排序。
5. **密码明文比对**：测试项目简化，生产环境应加盐哈希。
6. **流式接口未接入缓存**：命中缓存后无法保持逐字输出效果，需要额外设计。
7. **提示词约束可更严**：资料外问题被拒绝时，模型偶尔仍会补充通用常识。

---

## 八、项目结构

```
src/main/java/com/docqa/
├── DocQaApplication.java          启动类
├── config/
│   ├── AuthInterceptor.java       Token 鉴权拦截器
│   └── WebConfig.java             拦截器注册（放行登录）
├── context/UserContext.java       ThreadLocal 用户上下文
├── controller/
│   ├── UserController.java        登录
│   ├── DocumentController.java   文档上传 / 片段查看
│   ├── ChatController.java       直接对话
│   ├── AskController.java        RAG 问答 + 缓存
│   └── StreamController.java     SSE 流式问答
├── mapper/                       MyBatis-Plus Mapper（3 个）
├── model/                        实体类（4 个）
└── service/
    ├── DocumentService.java      切分、向量化、检索、部门过滤
    ├── AnswerCacheService.java   Redis 热门问答缓存
    ├── ChatSessionService.java  多轮对话记忆
    └── UserService.java         登录与 token 管理
src/main/resources/
├── application.yaml
└── db/schema.sql                  建库建表脚本
```
