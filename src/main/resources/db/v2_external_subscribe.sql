-- 第三方订阅源与连通节点（手工执行）
CREATE TABLE IF NOT EXISTS `v2_external_subscribe_source` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `name` varchar(128) NOT NULL COMMENT '源名称',
  `url` varchar(2048) NOT NULL COMMENT '订阅地址',
  `enable` tinyint NOT NULL DEFAULT 0 COMMENT '0禁用 1启用',
  `pre_proxy_enable` tinyint NOT NULL DEFAULT 0 COMMENT '0直连 1自动前置代理(节点库可达节点)',
  `remark` varchar(512) DEFAULT NULL COMMENT '备注',
  `group_id` json DEFAULT NULL COMMENT '可见权限组 ID，空或 null 表示所有用户可见',
  `name_filters` json DEFAULT NULL COMMENT '名称过滤规则 [{pattern,replacement,regex}]',
  `last_sync_at` bigint DEFAULT NULL COMMENT '上次同步时间(秒)',
  `last_sync_status` varchar(32) DEFAULT NULL COMMENT 'success/failed/running',
  `last_sync_message` varchar(1024) DEFAULT NULL COMMENT '同步摘要或错误信息',
  `traffic_upload` bigint DEFAULT NULL COMMENT '上游已上报传(字节)',
  `traffic_download` bigint DEFAULT NULL COMMENT '上游已报下载(字节)',
  `traffic_total` bigint DEFAULT NULL COMMENT '上游套餐总量(字节),0或不填视为不限或未知',
  `traffic_expire` bigint DEFAULT NULL COMMENT '上游套餐到期(unix秒)',
  `traffic_exhausted` tinyint NOT NULL DEFAULT 0 COMMENT '1=流量已用尽,下发时排除该源节点',
  `created_at` bigint DEFAULT NULL,
  `updated_at` bigint DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='第三方订阅源';

CREATE TABLE IF NOT EXISTS `v2_external_subscribe_node` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `source_id` bigint NOT NULL COMMENT '所属订阅源',
  `name` varchar(255) NOT NULL COMMENT '节点名称',
  `protocol` varchar(64) DEFAULT NULL COMMENT '协议类型',
  `share_uri` text COMMENT '分享链接(可空)',
  `singbox_outbound` longtext NOT NULL COMMENT 'sing-box outbound JSON',
  `fingerprint` varchar(64) NOT NULL COMMENT '同源去重指纹',
  `reachable` tinyint NOT NULL DEFAULT 0 COMMENT '0不通 1连通',
  `last_check_at` bigint DEFAULT NULL COMMENT '上次探测时间(秒)',
  `sort` int DEFAULT 0,
  `created_at` bigint DEFAULT NULL,
  `updated_at` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_source_fingerprint` (`source_id`, `fingerprint`),
  KEY `idx_source_reachable` (`source_id`, `reachable`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='第三方订阅可达节点缓存';

-- 已有库升级：
-- ALTER TABLE `v2_external_subscribe_source`
--   ADD COLUMN `name_filters` json DEFAULT NULL COMMENT '名称过滤规则 [{pattern,replacement,regex}]' AFTER `remark`;
-- ALTER TABLE `v2_external_subscribe_source`
--   ADD COLUMN `group_id` json DEFAULT NULL COMMENT '可见权限组 ID，空或 null 表示所有用户可见' AFTER `remark`;
-- ALTER TABLE `v2_external_subscribe_source`
--   ADD COLUMN `pre_proxy_enable` tinyint NOT NULL DEFAULT 0 COMMENT '0直连 1自动前置代理' AFTER `enable`;
-- ALTER TABLE `v2_external_subscribe_source`
--   ADD COLUMN `traffic_upload` bigint DEFAULT NULL COMMENT '上游已上报传(字节)' AFTER `last_sync_message`,
--   ADD COLUMN `traffic_download` bigint DEFAULT NULL COMMENT '上游已报下载(字节)' AFTER `traffic_upload`,
--   ADD COLUMN `traffic_total` bigint DEFAULT NULL COMMENT '上游套餐总量(字节)' AFTER `traffic_download`,
--   ADD COLUMN `traffic_expire` bigint DEFAULT NULL COMMENT '上游套餐到期(unix秒)' AFTER `traffic_total`,
--   ADD COLUMN `traffic_exhausted` tinyint NOT NULL DEFAULT 0 COMMENT '1=流量已用尽,下发时排除该源节点' AFTER `traffic_expire`;
