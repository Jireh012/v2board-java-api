package com.v2board.api.service.external;

import com.v2board.api.mapper.ExternalSubscribeNodeMapper;
import com.v2board.api.mapper.ExternalSubscribeSourceMapper;
import com.v2board.api.model.ExternalSubscribeNode;
import com.v2board.api.model.ExternalSubscribeSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExternalSubscribeNodeServiceTrafficTest {

    @Mock ExternalSubscribeSourceMapper sourceMapper;
    @Mock ExternalSubscribeNodeMapper nodeMapper;
    @InjectMocks ExternalSubscribeNodeService nodeService;

    @Test
    void listReachableAsServerMaps_skipsExhaustedSources() {
        ExternalSubscribeSource live = enabled(1L, 0);
        ExternalSubscribeSource dead = enabled(2L, 1);
        when(sourceMapper.selectList(any())).thenReturn(List.of(live, dead));
        when(nodeMapper.selectList(any())).thenReturn(List.of(
                node(10L, 1L, "live-node"),
                node(20L, 2L, "dead-node")
        ));

        List<Map<String, Object>> out = nodeService.listReachableAsServerMaps(null);
        assertEquals(1, out.size());
        assertEquals("live-node", out.get(0).get("name"));
    }

    @Test
    void listReachableAsServerMaps_skipsBlockedNames() {
        ExternalSubscribeSource live = enabled(1L, 0);
        when(sourceMapper.selectList(any())).thenReturn(List.of(live));
        when(nodeMapper.selectList(any())).thenReturn(List.of(
                node(84800L, 1L, "免费节点"),
                node(84802L, 1L, "禁止售卖"),
                node(847999L, 1L, "TOTAPP"),
                node(848001L, 1L, "公益订阅"),
                node(11L, 1L, "HK-01")
        ));

        List<Map<String, Object>> out = nodeService.listReachableAsServerMaps(null);
        assertEquals(1, out.size());
        assertEquals("HK-01", out.get(0).get("name"));
    }

    @Test
    void listReachableAsServerMaps_emptyGroupVisibleToAnyUser() {
        ExternalSubscribeSource unset = enabled(1L, 0);
        ExternalSubscribeSource empty = enabled(2L, 0);
        empty.setGroupId("[]");
        when(sourceMapper.selectList(any())).thenReturn(List.of(unset, empty));
        when(nodeMapper.selectList(any())).thenReturn(List.of(
                node(10L, 1L, "unset-node"),
                node(20L, 2L, "empty-node")
        ));

        assertEquals(List.of("unset-node", "empty-node"), names(nodeService.listReachableAsServerMaps(null)));
        assertEquals(List.of("unset-node", "empty-node"), names(nodeService.listReachableAsServerMaps(5)));
    }

    @Test
    void listReachableAsServerMaps_configuredGroupMatchesOnlyThatUser() {
        ExternalSubscribeSource restricted = enabled(1L, 0);
        restricted.setGroupId("[1,2]");
        when(sourceMapper.selectList(any())).thenReturn(List.of(restricted));
        when(nodeMapper.selectList(any())).thenReturn(List.of(node(10L, 1L, "vip-node")));

        assertEquals(List.of(), names(nodeService.listReachableAsServerMaps(null)));
        assertEquals(List.of(), names(nodeService.listReachableAsServerMaps(9)));
        assertEquals(List.of("vip-node"), names(nodeService.listReachableAsServerMaps(2)));
    }

    @Test
    void listReachableAsServerMaps_filtersSourcesBeforeLogicalDedupe() {
        ExternalSubscribeSource hidden = enabled(1L, 0);
        hidden.setGroupId("[9]");
        ExternalSubscribeSource visible = enabled(2L, 0);
        visible.setGroupId("[1]");
        when(sourceMapper.selectList(any())).thenReturn(List.of(hidden, visible));
        when(nodeMapper.selectList(any())).thenReturn(List.of(
                node(1L, 1L, "hidden-copy", "dup.example", "same-pass"),
                node(2L, 2L, "visible-copy", "dup.example", "same-pass")
        ));

        assertEquals(List.of("visible-copy"), names(nodeService.listReachableAsServerMaps(1)));
    }

    private static ExternalSubscribeSource enabled(long id, int exhausted) {
        ExternalSubscribeSource s = new ExternalSubscribeSource();
        s.setId(id);
        s.setEnable(1);
        s.setTrafficExhausted(exhausted);
        return s;
    }

    private static List<String> names(List<Map<String, Object>> servers) {
        List<String> names = new ArrayList<>();
        for (Map<String, Object> server : servers) {
            names.add(String.valueOf(server.get("name")));
        }
        return names;
    }

    private static ExternalSubscribeNode node(long id, long sourceId, String name) {
        return node(id, sourceId, name, name + ".example", "p");
    }

    private static ExternalSubscribeNode node(long id, long sourceId, String name, String server, String password) {
        ExternalSubscribeNode n = new ExternalSubscribeNode();
        n.setId(id);
        n.setSourceId(sourceId);
        n.setName(name);
        n.setReachable(1);
        n.setSort((int) id);
        n.setProtocol("trojan");
        n.setSingboxOutbound("{\"type\":\"trojan\",\"tag\":\"" + name
                + "\",\"server\":\"" + server + "\",\"port\":443,\"password\":\"" + password + "\"}");
        return n;
    }
}
