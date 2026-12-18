package com.v2board.api.service.external;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Detects third-party nodes that must not be stored or delivered:
 * info pseudo-nodes (traffic / expire banners) and blocked commercial names.
 */
public final class ExternalInfoNode {

    /**
     * Names commonly injected by panels as fake proxies for display in clients.
     */
    private static final Pattern INFO_NAME = Pattern.compile(
            "(?i)("
                    + "剩余流量"
                    + "|套餐到期"
                    + "|距离下次重置"
                    + "|过期时间"
                    + "|到期时间"
                    + "|流量重置"
                    + "|重置剩余"
                    + "|expire\\s*time"
                    + "|traffic\\s*(left|remain)"
                    + "|package\\s*expire"
                    + "|剩余\\s*流量"
                    + ")"
    );

    /** Real proxies that must not be resold or given to users. */
    private static final Pattern BLOCKED_NAME = Pattern.compile(
            "(?i)免费节点|禁止售卖|公益订阅|TOTAPP");

    private ExternalInfoNode() {
    }

    public static boolean isInfoName(String name) {
        String n = normalizeName(name);
        return n != null && INFO_NAME.matcher(n).find();
    }

    public static boolean isBlockedName(String name) {
        String n = normalizeName(name);
        return n != null && BLOCKED_NAME.matcher(n).find();
    }

    /** Info banners or blocked commercial names — drop from sync / delivery / admin list. */
    public static boolean shouldDrop(String name) {
        return isInfoName(name) || isBlockedName(name);
    }

    public static boolean isInfoNode(CanonicalExternalNode node) {
        return node != null && shouldDrop(node.getName());
    }

    /** Remove dropped nodes in-place; returns removed count. */
    public static int removeFrom(List<CanonicalExternalNode> nodes) {
        if (nodes == null || nodes.isEmpty()) {
            return 0;
        }
        int before = nodes.size();
        nodes.removeIf(ExternalInfoNode::isInfoNode);
        return before - nodes.size();
    }

    private static String normalizeName(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        // strip common security / emoji prefixes used in delivery
        return name.trim().replaceFirst("^[🔒⚠️\\s]+", "");
    }

}
