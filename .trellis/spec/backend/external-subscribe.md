# External Subscribe Sync Contracts

> Executable contracts for third-party subscription sync (`v2_external_subscribe_*`).

---

## Scenario: Sync status lifecycle (`last_sync_status`)

### 1. Scope / Trigger

- Trigger: Durable DB field `last_sync_status` is paired with an in-memory `AtomicBoolean` lock.
- Restart / process kill clears the lock but **does not** clear DB `running`, so admin UI can stick on「同步中」/ `RUNNING`.
- Cross-layer: Service → MySQL → Admin list API → Vue badge.

### 2. Signatures

**Tables** (`src/main/resources/db/v2_external_subscribe.sql`):

- `v2_external_subscribe_source.last_sync_status` — `varchar(32)`, values: `success` | `failed` | `running` | null
- `v2_external_subscribe_source.last_sync_message` — `varchar(1024)`
- `v2_external_subscribe_source.last_sync_at` — unix seconds

**Service** (`ExternalSubscribeSyncService`):

```java
@EventListener(ApplicationReadyEvent.class)
void onApplicationReady();                 // recoverInterruptedSyncs("服务重启，同步中断")

int recoverInterruptedSyncs(String message); // UPDATE all status=running → failed

void syncAll();                            // acquire lock → recover → sync enabled sources
void syncOne(Long id);                     // acquire lock → recover → sync one
```

**Admin API** (`AdminExternalSubscribeController`):

| Method | Path | Behavior |
|--------|------|----------|
| GET | `/api/v1/admin/external-subscribe/fetch` | Returns `last_sync_status`, `last_sync_message`, `last_sync_at` |
| POST | `/api/v1/admin/external-subscribe/sync?id=` | Starts `syncOne` on a background thread; returns `true` immediately |
| POST | `/api/v1/admin/external-subscribe/sync-all` | Starts `syncAll` on a background thread |

### 3. Contracts

**Status transitions**

| From | To | When |
|------|----|------|
| * | `running` | Start of `syncSourceInternal` (`message` = `同步中`) |
| `running` | `success` | Parse/probe finished (`message` = summary) |
| `running` | `failed` | Exception, or recovery after restart / before new sync |
| `running` (zombie) | `failed` | `ApplicationReadyEvent` or after lock acquired |

**Lock**

- Process-local `AtomicBoolean running`.
- Single-instance assumption: after lock is acquired, any DB row still `running` is a dead job → mark `failed`.
- Concurrent `syncOne` while lock held → `BusinessException(500, "同步任务正在进行中，请稍后再试")`.
- Concurrent `syncAll` while lock held → skip (log only).

**List row fields (snake_case JSON)**

| Field | Type | Notes |
|-------|------|-------|
| `last_sync_status` | string \| null | `success` / `failed` / `running` |
| `last_sync_message` | string \| null | Truncated to ≤1000 chars on write |
| `last_sync_at` | number \| null | Unix seconds |

> **UI**: Admin「上次同步」must show **status + `last_sync_at` time + message** together. Do not use `message || fmtTime(at)` — when message exists the timestamp disappears.

### 4. Validation & Error Matrix

| Condition | Result |
|-----------|--------|
| Source id missing | `BusinessException(500, "订阅源不存在")` |
| Sync already in progress (`syncOne`) | `BusinessException(500, "同步任务正在进行中，请稍后再试")` |
| Empty URL | finish `failed` — `订阅地址为空` |
| sing-box unavailable | finish `failed` — configure `v2board.external-subscribe.sing-box-path` |
| JVM restart mid-sync | On next boot: all `running` → `failed` / `服务重启，同步中断` |
| New sync after crash without boot recovery | After lock: leftover `running` → `failed` / `上次同步异常中断` |

### 5. Good / Base / Bad Cases

- **Good**: Sync completes → status `success`, message like `解析 N 个，连通 M 个`.
- **Base**: Empty parse → `success` with `未解析到节点`, nodes for source cleared.
- **Bad**: Kill process while status=`running` and **no** startup recovery → UI stuck on RUNNING (forbidden regression).
- **Bad**: Swallow convert/sync errors without updating `last_sync_status` → same stuck UI.

### 6. Tests Required

- **Unit**: `recoverInterruptedSyncs` updates every `running` row to `failed` with given message; returns count.
- **Unit**: `syncOne` when lock held throws `BusinessException` with「同步任务正在进行中」.
- **Integration / boot**: Insert source with `last_sync_status=running`, publish `ApplicationReadyEvent` (or start context) → assert status=`failed` and message contains `服务重启`.
- **Integration**: Happy-path sync ends with `success` (mock fetcher + probe).

### 7. Wrong vs Correct

#### Wrong

```java
// Set DB running, rely only on in-memory AtomicBoolean finally block
source.setLastSyncStatus("running");
sourceMapper.updateById(source);
// ... long probe ...
// Process killed → DB forever "running", UI shows 同步中
```

#### Correct

```java
@EventListener(ApplicationReadyEvent.class)
public void onApplicationReady() {
    recoverInterruptedSyncs("服务重启，同步中断");
}

public void syncOne(Long id) {
    if (!running.compareAndSet(false, true)) {
        throw new BusinessException(500, "同步任务正在进行中，请稍后再试");
    }
    try {
        recoverInterruptedSyncs("上次同步异常中断");
        // then syncSourceInternal...
    } finally {
        running.set(false);
    }
}
```

---

## Design Decision: Durable status + process lock

**Context**: Sync is long-running (fetch + sing-box probe) and exposed asynchronously via admin API threads.

**Options**:
1. In-memory status only — lost on restart; list API cannot show progress.
2. DB status without recovery — UI can stick on `running` after crash.
3. DB status + startup/pre-sync recovery — chosen.

**Decision**: Persist `running/success/failed` in MySQL; recover zombies on `ApplicationReadyEvent` and whenever a new sync acquires the process lock.

---

## Scenario: Drop upstream info pseudo-nodes and blocked names

### 1. Scope / Trigger

- Upstream subscribe often injects fake proxies named like `剩余流量：…` / `套餐到期：…` for client UI.
- Some real proxies must not be resold (`免费节点`, `禁止售卖`, `公益订阅`, `TOTAPP`).
- Third-party ingest must **not** store or emit these into user subscribe.

### 2. Contract

- Detector: `ExternalInfoNode.shouldDrop` (`isInfoName` or `isBlockedName`) / `removeFrom`
- Sync: after name filters, drop before probe/upsert (next sync also deletes previously stored ones via `seen`)
- Delivery: `listReachableAsServerMaps` and admin `listBySourceId` skip dropped names as a safety net
- Pre-proxy: `listPreProxyCandidates` skips dropped names

### 3. Wrong vs Correct

#### Wrong

```java
// Keep "剩余流量：58.73 GB" or "禁止售卖" as a reachable node in external list
```

#### Correct

```java
ExternalInfoNode.removeFrom(parsed); // before probeAll / upsert
```

---

## Scenario: Subscribe fetch User-Agent

### 1. Scope / Trigger

- Some upstream panels return **HTTP 403** with body `The User-Agent has been blocked` for non-client UAs.
- Clients like v2rayN / Clash Verge still work against the same URL.

### 2. Contract

`ExternalSubscribeFetcher` must request with common client UAs (e.g. `clash-verge/…`, `ClashMetaForAndroid/…`, `v2rayN/…`) and **retry the next UA on 403 UA-block**, not a custom `v2board-java-api/…` string alone.

### 3. Wrong vs Correct

#### Wrong

```java
conn.setRequestProperty("User-Agent", "v2board-java-api/external-subscribe");
```

#### Correct

```java
// try clash-verge → ClashMeta → v2rayN; continue only on UA-block 403
```

---

## Scenario: Per-source display-name filters (`name_filters`)

### 1. Scope / Trigger

- Admin edits source → saves `name_filters` JSON → next sync rewrites node display names.

### 2. Storage / API

- Column: `v2_external_subscribe_source.name_filters` (`json`, nullable / `[]`)
- Wire: `name_filters: [{ pattern, replacement, regex }]`
- `replacement` may be `""` (delete match)
- `regex=true` → Java `Matcher.replaceAll` (supports `$1`); invalid pattern → **reject on save**

### 3. Apply

- After parse, before probe/upsert: `ExternalNameFilter.applyFiltersToParsed`
- Updates `name`, outbound `tag`, and `share_uri` via `ExternalNodeIdentity.rewriteShareUriName`
- `rewriteShareUriName` updates `#fragment` **and** `vmess://` base64 JSON `ps` (many clients read `ps`, not the fragment)
- Delivery (`GeneralHandler` / Shadowrocket) rebuilds share URI from `singbox_outbound` (probe source of truth), then `rewriteShareUriName`. Do not emit the stored `share_uri` when outbound is present — Clash/JSON sync historically dropped `insecure` / transport / Reality, so Shadowrocket fails while admin still marks reachable.
- Blank result after filters → keep original name
- Does **not** change logical-key fingerprint

### 4. Wrong vs Correct

#### Wrong

```java
// Apply filters only in listReachableAsServerMaps — admin node list stays unfiltered
// Or rewrite only share_uri #fragment for vmess — clients still show old ps
int hash = share.indexOf('#');
share = base + "#" + encode(name);
```

#### Correct

```java
ExternalNameFilter.applyFiltersToParsed(parsed, ExternalNameFilter.fromJson(source.getNameFilters()));
// then probe + upsert
// share_uri / GeneralHandler: ExternalNodeIdentity.rewriteShareUriName(share, name)
```

---

## Scenario: Logical-key fingerprint and subscribe dedupe

### 1. Scope / Trigger

- Sync parse stores `fingerprint` from **logical identity**, not full outbound JSON.
- Subscribe merge must not emit duplicate third-party nodes across enabled sources.

### 2. Signatures

`ExternalNodeIdentity`:

```java
String logicalKey(Map<String, Object> outbound);
// type.lower|server.lower|port|uuid-or-password
String fingerprint(Map<String, Object> outbound); // SHA-256 hex[:32] of logicalKey
void applyDisplayName(Map<String, Object> server, String name);
```

`ExternalSubscribeNodeService.listReachableAsServerMaps()`:

1. Load reachable nodes for enabled sources that are **not traffic-exhausted** (`sort ASC`, `id ASC`)
2. Dedupe by `logicalKey` — **first wins**
3. If display names collide after dedupe, rename to `name1`, `name2`, … and sync clash/tag/share_uri
4. Return list (Controller then applies `⚠️ ` markers)

### 3. Contracts

| Piece | Behavior |
|-------|----------|
| Credential | Prefer `uuid`; else `password`; else empty |
| Within-source sync | Same logical key → one row (`uk_source_fingerprint` + parser `dedupe`) |
| Cross-source | Delivery-time dedupe only; admin per-source list stays raw DB rows |
| Name numbering | Only when ≥2 remaining nodes share exact `name`; unique names unchanged |
| Markers | Numbering **before** `applyNodeSecurityMarkers` |

### 4. Wrong vs Correct

#### Wrong

```java
// fingerprint = SHA256(full outbound JSON including tag/tls utls)
```

#### Correct

```java
fingerprint = SHA256(logicalKey(outbound)); // ignores tag / TLS client fingerprint variants
```

---

## Scenario: Pre-proxy fetch (`pre_proxy_enable`)

### 1. Scope / Trigger

- Admin toggle on source: fetch remote subscribe URL via an auto-picked library node (HTTP proxy through temporary sing-box mixed).
- UI exposes **only** the toggle — no manual node picker.

### 2. Signatures

```
v2_external_subscribe_source.pre_proxy_enable  -- tinyint 0|1, default 0
Admin save/fetch JSON field: pre_proxy_enable
ExternalSubscribeSyncService.fetchSubscribeContent(source)
SingBoxProbeService.openHttpProxy(outbound) -> LocalHttpProxySession (AutoCloseable)
ExternalSubscribeFetcher.fetchResult(url, Proxy)   -- null Proxy = direct; subscribe sync reads body + subscription-userinfo
ExternalSubscribeFetcher.fetch(url, Proxy)         -- body only (rule-template / fallback)
```

### 3. Contracts

| `pre_proxy_enable` | Behavior |
|--------------------|----------|
| `0` / null | Direct `fetcher.fetch(url)` |
| `1` | Pick first reachable node from **other enabled, non-exhausted sources** (`sort ASC`, `id ASC`); open local HTTP proxy; `fetch(url, proxy)` |

- Empty candidate set → sync `failed`, message `前置代理已开启但无可用节点` (no silent direct fallback).
- Exclude current `source_id` (anti-loop / cold-start via other sources).
- Probe phase unchanged (still uses its own short-lived proxies).
- Client delivery must rebuild from the same outbound the probe used:
  - URI clients: `ShareUriConverter.singboxToUri`
  - Clash family: `ClashProxyConverter.singboxToClash`
  - Conf clients: `ExternalServerAdapter` flatten (keep `insecure` / WS / Reality / HY2 `obfs`)
  - Sing-box: emit outbound as-is
  Do not prefer stored `share_uri` / `clash_proxy` when outbound is present.

### 4. Wrong vs Correct

#### Wrong
```java
if (preProxy && pick() == null) return fetcher.fetch(url); // silent direct
```

#### Correct
```java
if (preProxy && pick() == null) throw new IllegalStateException("前置代理已开启但无可用节点");
```

---

## Scenario: Exclude traffic-exhausted third-party sources

### 1. Scope / Trigger

- Upstream panels expose quota via HTTP `subscription-userinfo` (`upload=; download=; total=; expire=`) and/or info pseudo-nodes named like `剩余流量：0 GB`.
- When that source's traffic is used up, its nodes must not appear in user subscribe output, and must not be used as pre-proxy.

### 2. Signatures

```
v2_external_subscribe_source.traffic_upload / traffic_download / traffic_total / traffic_expire  -- bigint nullable
v2_external_subscribe_source.traffic_exhausted  -- tinyint 0|1, default 0
ExternalSubscribeFetcher.fetchResult(url[, proxy]) -> FetchResult(body, subscriptionUserinfo)
ExternalSubscribeTraffic.resolve(userinfo, parsedBeforeInfoDrop) -> Snapshot
Admin fetch JSON: traffic_upload, traffic_download, traffic_total, traffic_expire, traffic_exhausted
```

### 3. Contracts

| Condition | Behavior |
|-----------|----------|
| `total > 0` and `upload + download >= total` | `traffic_exhausted=1` |
| `total` missing or `0` | Not exhausted from header (unlimited / unknown) |
| Info-node remaining parses to `<= 0` (含负数 / 「已用完」) | `traffic_exhausted=1` even if header missing / unlimited |
| Info-node remaining `> 0` and header has no `total>0` | Persist as `traffic_total=remaining`, used=0 so admin list can show 剩余流量 |
| No header and no remaining-traffic name | Do **not** exclude (keep previous behavior) |
| Sync **failed** | Do **not** clear last traffic fields |
| Sync **success** (including empty parse) | Persist snapshot; nulls written via `LambdaUpdateWrapper` |
| `expire` only | Not treated as exhausted |
| Delivery | `listReachableAsServerMaps` skips `traffic_exhausted=1` |
| Pre-proxy | `listPreProxyCandidates` skips exhausted sources |
| Admin node list | Still shows stored nodes for diagnosis |

Info pseudo-nodes remain dropped from storage (`ExternalInfoNode.removeFrom`) **after** remaining-traffic is read.

### 4. Wrong vs Correct

#### Wrong

```java
ExternalInfoNode.removeFrom(parsed); // then try to read 「剩余流量」 from remaining nodes
// or keep delivering reachable nodes when upload+download >= total
```

#### Correct

```java
Snapshot snap = ExternalSubscribeTraffic.resolve(userinfo, parsed); // before removeFrom
persistTraffic(source, snap);
ExternalInfoNode.removeFrom(parsed);
```

### 5. Tests Required

- Unit: `upload+download >= total` → exhausted; `total=0` → not exhausted; no header/name → not exhausted
- Unit: info-node `剩余流量：0 GB` / 「已用完」 / `剩余流量：-1.5 GB` → exhausted
- Unit: `listReachableAsServerMaps` omits exhausted source nodes
- Unit: `listPreProxyCandidates` omits exhausted sources

---

## Scenario: Configurable auto-sync (`subscribe.external_sync_*`)

### 1. Scope / Trigger

- Admin system config「订阅」controls automatic `syncAll` cadence.
- Manual admin `sync` / `sync-all` always available (ignores enable).
- Cross-layer: ConfigService → `ExternalSubscribeSyncScheduler` → `ExternalSubscribeSyncService.syncAll`.

### 2. Signatures / keys

Under nested `subscribe` (DB `v2_system_config`):

| Key | Type | Default seed |
|-----|------|----------------|
| `external_sync_enable` | 0/1 | `0` if yml/env cron is `-`/blank; else `1` |
| `external_sync_mode` | `interval` \| `cron` | `interval` (or `cron` when seeding non-default env cron) |
| `external_sync_interval_value` | int ≥ 1 | `30` |
| `external_sync_interval_unit` | `minute` \| `hour` \| `day` | `minute` |
| `external_sync_cron` | Spring 6-field | from `v2board.external-subscribe.cron` or `0 */30 * * * *` |

```java
ExternalSyncSettings ConfigService.getExternalSyncSettings();
void ConfigService.validateExternalSyncInSaveBody(body); // on save when keys present
ExternalSubscribeSyncScheduler.rescheduleFromConfig();   // ApplicationReady + after save(subscribe)
```

`v2board.external-subscribe.cron` only seeds defaults; runtime ticks read merged DB config.

### 3. Contracts

| Condition | Behavior |
|-----------|----------|
| enable=0 | Cancel scheduled task; no auto `syncAll` |
| mode=interval | `PeriodicTrigger` **fixedDelay** (`setFixedRate(false)`), initial delay = period |
| mode=cron | `CronTrigger`; `-` is **not** a disable signal |
| save(subscribe) | Persist then `rescheduleFromConfig()` (no restart) |
| Old `@Scheduled` on ExternalSubscribeSchedule | **Removed** — must not double-fire |

### 4. Validation (enable=1)

| Mode | Rule |
|------|------|
| interval | value ≥ 1; unit ∈ {minute,hour,day}; caps minute≤10080 / hour≤168 / day≤30 |
| cron | `CronExpression.parse` OK; reject empty / `-` |

enable=0 → soft (draft fields may be invalid).

### 5. Wrong vs Correct

#### Wrong

```java
@Scheduled(cron = "${v2board.external-subscribe.cron:0 */30 * * * *}")
public void syncExternalSubscriptions() { syncService.syncAll(); }
// + also dynamic scheduler → double fire
```

#### Correct

```java
// only ExternalSubscribeSyncScheduler, driven by subscribe.external_sync_*
if (!settings.enabled()) { cancel; return; }
```

---

## Scenario: Source permission groups on user subscribe

### 1. Scope / Trigger

- Admin assigns zero or more server-group ids on a third-party source.
- User subscribe must include that source's reachable nodes only when the user's single `group_id` is in the list.
- Null or empty `group_id` stays visible to every available user, including users with a null group. This is the opposite of panel nodes, where an empty `group_id` matches nobody.

### 2. Signatures

```
v2_external_subscribe_source.group_id  -- json, nullable. null = unrestricted
ExternalSourceGroup.visibleTo(String groupIdJson, Integer userGroupId) -> boolean
ExternalSourceGroup.normalizeForSave(Object raw) -> String|null
ExternalSourceGroup.toApiList(String json) -> List<Integer>   -- never null
ExternalSubscribeNodeService.listReachableAsServerMaps(Integer userGroupId)
ClientController.subscribe(String flag, HttpServletRequest, HttpServletResponse)
  passes user.getGroupId(); do not add parameters (dynamic route reflection)
Admin GET  /api/v1/admin/external-subscribe/fetch   field group_id: number[]
Admin POST /api/v1/admin/external-subscribe/save    body group_id: number[] | null | omitted
```

Existing-database upgrade (run before deploying a backend that maps the column):

```sql
ALTER TABLE `v2_external_subscribe_source`
  ADD COLUMN `group_id` json DEFAULT NULL COMMENT '可见权限组 ID，空或 null 表示所有用户可见' AFTER `remark`;
```

### 3. Contracts

| Layer | Contract |
|-------|----------|
| Stored value | `null` when unrestricted. Otherwise a JSON array of positive ints, deduped, ascending, e.g. `[1,2]` |
| Fetch | `group_id` is always a JSON array. Unconfigured or unreadable stored JSON becomes `[]` |
| Save empty | `null`, missing, or `[]` → SQL `NULL`. `updateById` skips null fields, so clear with `LambdaUpdateWrapper.set(groupId, null)` |
| Save ids | Positive integers only. Numeric strings accepted. Do not require the id to still exist in `v2_server_group` |
| `/update` | Toggles `enable` only. Must not change `group_id` |
| Delivery | After `enable=1` and `traffic_exhausted!=1`, `visibleTo` drops sources, **then** logical-key dedupe runs on the remaining nodes |
| `visibleTo` empty | `null`, blank, `[]`, JSON `null` → true for any user group, including null |
| `visibleTo` list | User group equals one element (number or numeric string). Null user group → false |
| `visibleTo` corrupt | Not an array, or any element is not a positive int → false (fail closed) |
| Admin nodes / sync / pre-proxy | `listBySourceId`, `countBySourceIds`, `listPreProxyCandidates` ignore user groups |

### 4. Validation & Error Matrix

| Condition | Result |
|-----------|--------|
| `group_id` not a collection, or contains 0, negative, fraction, blank, or non-numeric text | `BusinessException(500, "权限组参数无效")` |
| Duplicate ids | Stored once, ascending |
| Deleted group id left on the source | No longer matches any user; admin list may show `#id` |
| Column missing while entity maps `group_id` | Every source query fails. Apply `ALTER` before that deploy |

### 5. Good / Base / Bad Cases

- **Good**: Source `[1,2]`, user group `2` → nodes included. User group `9` or null → excluded.
- **Base**: `group_id` null on an enabled, non-exhausted source → nodes included for every available user.
- **Bad**: Dedupe across all sources first, then drop by group. A hidden source can consume the logical key and hide the copy the user is allowed to see.

### 6. Tests Required

- `ExternalSourceGroupTest`: empty/null allows everyone; `[1,2]` and `["1"]` match; null user group does not match a list; corrupt JSON is not visible; save rejects non-positive ids; `toApiList` never returns null.
- `ExternalSubscribeNodeServiceTrafficTest`: empty group visible to null and to any group; configured group matches only that user; the same logical node on a hidden source and a visible source is still delivered from the visible source.

### 7. Wrong vs Correct

#### Wrong

```java
if (serverGroupIds == null || serverGroupIds.isEmpty()) return false; // panel rule
listReachableAsServerMaps(); // no user; dedupe before group filter
```

#### Correct

```java
// empty source group_id → visible
externalSubscribeNodeService.listReachableAsServerMaps(user.getGroupId());
```

---

## Related: Client node naming

Reachable external nodes enter subscribe output via `ExternalSubscribeNodeService.listReachableAsServerMaps(userGroupId)` (`type=external`). Group and traffic filters run before dedupe; see the scenario above.

Panel vs external **display name prefixes** (`🔒 ` / `⚠️ `) and Clash/Sing-box/share-URI sync rules live in [subscribe-delivery.md](./subscribe-delivery.md) — do not only mutate `server.name`.
