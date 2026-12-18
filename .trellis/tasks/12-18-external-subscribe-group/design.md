# Design: 第三方订阅源权限组

## Storage

`v2_external_subscribe_source` 新增可空列，追加到 `src/main/resources/db/v2_external_subscribe.sql` 的建表语句，并附带已有库升级语句：

```sql
`group_id` json DEFAULT NULL COMMENT '可见权限组 ID，空或 null 表示所有用户可见'
```

```sql
ALTER TABLE `v2_external_subscribe_source`
  ADD COLUMN `group_id` json DEFAULT NULL COMMENT '可见权限组 ID，空或 null 表示所有用户可见' AFTER `remark`;
```

本表由 Java 独占，不跟 PHP 共写。实体字段与 `nameFilters` 一样用 `String` 存 JSON 文本，避免为这一列打开 `autoResultMap`。解析放在新的 `ExternalSourceGroup`，读的时候同时接受数字和数字字符串。

写入规范化为升序去重后的 JSON 数组，例如 `[1,2]`。空选择写成 `null`。

## Match rule

```text
visibleTo(groupIdJson, userGroupId):
  parsed empty or null -> true
  userGroupId == null  -> false
  else                  -> parsed contains userGroupId
```

比较前把元素收成 `int`。这与面板节点的包含关系相同，但空列表的含义相反：面板空列表不下发，订阅源空列表下发。不要复用 `ServerService.isUserGroupMatched` 的空列表结果。

## Delivery

`listReachableAsServerMaps(Integer userGroupId)`：

```text
enabled sources
  -> ExternalSubscribeTraffic.isDeliverable
  -> ExternalSourceGroup.visibleTo(source.groupId, userGroupId)
  -> load reachable nodes for remaining source ids
  -> drop info/blocked names
  -> existing dedupeAndNumberNames
```

`ClientController.subscribe` 传入 `user.getGroupId()`。

先滤源再去重。否则一个用户看不见的源可能先占住逻辑键，把用户能看见的另一份相同节点挤掉。

管理端 `listBySourceId`、`countBySourceIds`，以及 `ExternalSubscribeSyncService.listPreProxyCandidates` 保持现状。

## Admin API

`GET /api/v1/admin/external-subscribe/fetch` 增加：

```json
"group_id": [1, 2]
```

未配置时返回 `[]`，不返回 null。

`POST /api/v1/admin/external-subscribe/save` 读取 `group_id`：

- 缺省、`null`、`[]`：存 `null`
- 正整数数组：去重后按数字升序存储
- 其它形态：`BusinessException(500, "权限组参数无效")`

不校验 ID 是否仍在 `v2_server_group`。被删掉的组只是不再命中。

`/update` 只切换 `enable`，不改 `group_id`。

## Frontend (`v2board-ui`)

`src/api/admin/externalSubscribe.ts` 的源类型和 save body 增加 `group_id?: number[]`。

`AdminExternalSubscribeView.vue` 编辑弹窗在名称过滤下方增加权限组勾选，数据用现有 `fetchGroups()`。一个都不选可以保存。提示文案：不选表示所有用户可见；勾选后只有这些权限组能在订阅里看到该源节点。

列表名称单元格下显示权限组名称。空列表显示「全部用户」。ID 在当前组列表里找不到时显示 `#id`。

## Compatibility and rollout

1. 先在 MySQL 执行 `ALTER`。
2. 再部署后端。实体多了列之后，列不存在会让该表所有查询失败。
3. 再部署管理端。旧后端会忽略请求里的 `group_id`，所以界面可以晚于后端，不能早到用户以为已经生效。

已有行的 `group_id` 为 null，下发行为与现在相同。

回滚：恢复不按组过滤的下发代码即可。列留着不影响旧代码，前提是回滚版本的实体不再映射该列。

## Tradeoff

权限组存在源上，而不是每个第三方节点上。同一源的节点共享可见性，和「给订阅源配置权限组」一致，也避免同步时把组复制到节点行。

## Tests

- `ExternalSourceGroup`：null、`[]`、`[1,2]`、`["1"]`、用户组为空、非法 JSON。
- `ExternalSubscribeNodeServiceTrafficTest`：空组对任意用户可见；配置组只对命中用户可见；不可见源上的重复逻辑键不会挡住可见源。
