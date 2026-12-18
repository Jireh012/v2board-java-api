# 第三方订阅源权限组

## Goal

管理员给第三方订阅源勾选权限组后，只有 `group_id` 落在该列表里的可用用户，才能在订阅内容里拿到这个源的节点。未勾选时，该源继续对所有可用用户可见。

## Background

- 用户只有一个权限组：`User.groupId`（`v2_user.group_id`），来自套餐。
- 面板节点的 `group_id` 是多选 JSON 数组。`ServerService.isUserGroupMatched`（约 `ServerService.java:744`）要求用户组落在列表中；空列表不下发。
- 第三方订阅源表 `v2_external_subscribe_source` 目前没有权限组列（`src/main/resources/db/v2_external_subscribe.sql`）。
- 用户订阅唯一合并入口是 `ClientController.subscribe`（约 `ClientController.java:90-91`）：面板节点走 `getAvailableServers(user)`，第三方节点走 `ExternalSubscribeNodeService.listReachableAsServerMaps()`，后者不接收用户，启用且流量未用尽的源会进入每一个可用用户的订阅。
- 用户节点列表 `GET /api/v1/user/server/fetch` 只返回面板节点，不含第三方节点。
- 管理端编辑入口：`AdminExternalSubscribeController` 的 `fetch` / `save`，以及 `v2board-ui` 的 `AdminExternalSubscribeView.vue`。权限组数据来自现有 `GET /api/v1/admin/server/group/fetch`。
- 已确认：未配置权限组 = 所有可用用户可见（含 `group_id` 为空的用户）。配置后按命中过滤。

## Requirements

1. 订阅源可保存多个权限组 ID。空数组或 null 表示不限制。
2. 管理端编辑弹窗用与节点表单同类的多选勾选配置权限组，允许一个都不选。列表上能看出该源是「全部用户」还是哪些权限组。
3. 用户拉取订阅时，先按源过滤，再做现有的跨源逻辑键去重：
   - 源未配置权限组：任何可用用户都能拿到该源的可达节点。
   - 源已配置权限组：仅当用户 `group_id` 与列表中某一项相等时下发。用户 `group_id` 为空则拿不到该源。
   - 数字与数字字符串都算命中（与面板节点比较方式一致）。
4. 管理端源列表、节点列表、同步、流量用尽排除、前置代理选点不按用户权限组过滤。
5. 保存时只接受正整数 ID 列表；非法值拒绝保存。不要求 ID 当前仍存在于权限组表。
6. 线上库用手工 `ALTER` 增加可空 JSON 列。列未加上之前不能部署带该字段的后端。

## Acceptance Criteria

- [ ] 编辑订阅源可不选权限组并保存；再次打开仍为空；列表显示为全部用户可见。
- [ ] 勾选一个或多个权限组后保存，fetch 回显相同 ID。
- [ ] 未配置权限组的启用源：任意可用用户（含无权限组）的订阅仍包含该源可达节点。
- [ ] 已配置权限组的源：用户组命中时订阅包含该源节点；不命中或用户无权限组时不包含。
- [ ] 同一逻辑节点同时存在于「用户不可见的源」和「用户可见的源」时，用户仍能从可见源拿到该节点。
- [ ] 管理端仍能查看该源全部节点；同步与前置代理候选不因权限组变少。
- [ ] 非法 `group_id`（非数组、非正整数）保存失败并返回明确错误。
- [ ] 单元测试覆盖空组放行、命中、不命中、无用户组，以及「先过滤源再去重」。

## Out of Scope

- 不改变面板节点「空权限组不下发」的规则。
- 不把第三方节点加入 `GET /api/v1/user/server/fetch`。
- 不按权限组限制同步、探测、前置代理或管理端节点列表。
- 不支持一个用户属于多个权限组。
- 不在删除权限组时自动改写订阅源上的历史 ID。

## Decisions

| # | Decision | Choice |
|---|----------|--------|
| 1 | 未配置权限组 | 所有可用用户可见，避免上线后现有源从订阅消失 |
| 2 | 已配置时的匹配 | 用户单个 `group_id` 落在源的列表中即可见 |
| 3 | 过滤位置 | 只在用户订阅下发；先滤源，再沿用跨源去重 |
| 4 | 管理端与内部链路 | 不过滤 |
