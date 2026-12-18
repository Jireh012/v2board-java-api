# Implement: 第三方订阅源权限组

批准本规划并执行 `task.py start` 之后再改产品代码。

## Checklist

### Backend (`v2board-java-api`)

1. [x] DDL：`group_id` JSON 列写入 `src/main/resources/db/v2_external_subscribe.sql`（建表 + `ALTER` 注释）
2. [x] `ExternalSubscribeSource.groupId` 用 `String` 映射该列
3. [x] `ExternalSourceGroup`：解析、`visibleTo`、保存前规范化；非法值抛 `BusinessException`
4. [x] `ExternalSourceGroupTest`
5. [x] `AdminExternalSubscribeController.fetch/save` 读写 `group_id`；`/update` 不碰该字段
6. [x] `listReachableAsServerMaps(Integer userGroupId)` 先按流量与权限组滤源，再去重
7. [x] `ClientController.subscribe` 传入 `user.getGroupId()`
8. [x] 扩展 `ExternalSubscribeNodeServiceTrafficTest`：空组、命中、不命中、先滤源再去重
9. [x] 确认 `listBySourceId`、`countBySourceIds`、`listPreProxyCandidates` 没有调用新的用户组过滤

### Frontend (`v2board-ui`)

10. [x] `externalSubscribe.ts` 类型与 save body 增加 `group_id`
11. [x] `AdminExternalSubscribeView.vue`：加载权限组、弹窗多选、空选可保存、列表展示组名或「全部用户」

### Spec

12. [x] 实现完成后把本契约补进 `.trellis/spec/backend/external-subscribe.md`（Phase 3，不在开工前改 spec）

## Validation

```bash
mvn -Dtest=ExternalSourceGroupTest,ExternalSubscribeNodeServiceTrafficTest test
```

管理端在浏览器里走一遍：空选保存并回显、勾选保存并回显、列表文案。订阅下发用单测覆盖，不依赖线上用户。

## Rollback

- 下发过滤集中在 `listReachableAsServerMaps` 的源过滤。回滚时恢复为只按启用和流量过滤。
- `group_id` 列可留在库里。回滚的实体不能再映射这列，否则查询会在列已删除时失败。
- 部署顺序不可颠倒：先 `ALTER`，再后端，再管理端。

## Review gates

- [x] 未配置源对无权限组用户仍然可见
- [x] 已配置源不会出现在不匹配用户的订阅节点集
- [x] 去重发生在权限组过滤之后
- [x] 前置代理候选数量不因权限组减少
