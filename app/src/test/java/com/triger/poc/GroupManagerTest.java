package com.triger.poc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class GroupManagerTest {

    @Test
    public void buildAndParseJsonMessage_roundTrip() {
        long ts = 1710000000000L;
        String json = GroupManager.buildMessageJson("g1", "peerA", "hello", ts);
        assertTrue(json.contains("\"type\":\"group_msg\""));
        assertTrue(json.contains("\"groupId\":\"g1\""));

        GroupManager.ParsedMessage msg = GroupManager.parseGroupMessage(json);
        assertNotNull(msg);
        assertEquals("g1", msg.groupId);
        assertEquals("peerA", msg.senderId);
        assertEquals("hello", msg.text);
        assertEquals(ts, msg.timestamp);
    }

    @Test
    public void parseGroupMessage_rejectsWrongType() {
        String json = "{\"type\":\"dm\",\"groupId\":\"g1\",\"senderId\":\"p\",\"text\":\"hi\",\"ts\":1}";
        assertNull(GroupManager.parseGroupMessage(json));
    }

    @Test
    public void parseGroupMessage_rejectsMissingFields() {
        assertNull(GroupManager.parseGroupMessage("{\"type\":\"group_msg\",\"groupId\":\"\",\"senderId\":\"p\",\"text\":\"hi\",\"ts\":1}"));
        assertNull(GroupManager.parseGroupMessage("{\"type\":\"group_msg\",\"groupId\":\"g\",\"senderId\":\"p\",\"text\":\"\",\"ts\":1}"));
        assertNull(GroupManager.parseGroupMessage("not json"));
        assertNull(GroupManager.parseGroupMessage(null));
    }

    @Test
    public void parseFlatGroupMessage_roundTrip() {
        String payload = "GROUP_MSG:group-1:peer-xyz:hello world:with colon";
        GroupManager.ParsedMessage msg = GroupManager.parseFlatGroupMessage(payload);
        assertNotNull(msg);
        assertEquals("group-1", msg.groupId);
        assertEquals("peer-xyz", msg.senderId);
        assertEquals("hello world:with colon", msg.text);
        assertTrue(msg.timestamp > 0L);
    }

    @Test
    public void parseFlatGroupMessage_rejectsBad() {
        assertNull(GroupManager.parseFlatGroupMessage("GROUP_MSG:only:two"));
        assertNull(GroupManager.parseFlatGroupMessage("HELLO:x:y:z"));
        assertNull(GroupManager.parseFlatGroupMessage(null));
    }

    @Test
    public void groupAnnounce_roundTrip() {
        Group g = new Group("id-1", "My Group", "triger-group-id-1", 123L);
        String payload = GroupManager.buildGroupAnnounce(g);
        assertTrue(payload.startsWith("GROUP_ANNOUNCE:"));

        Group parsed = GroupManager.parseGroupAnnounce(payload);
        assertNotNull(parsed);
        assertEquals("id-1", parsed.id);
        assertEquals("triger-group-id-1", parsed.topicId);
        assertEquals("My Group", parsed.name);
    }

    @Test
    public void groupAnnounce_rejectsBad() {
        assertNull(GroupManager.parseGroupAnnounce("hello"));
        assertNull(GroupManager.parseGroupAnnounce("GROUP_ANNOUNCE:onlyone"));
        assertNull(GroupManager.parseGroupAnnounce(null));
    }

    @Test
    public void dedupKey_stableAndSensitive() {
        String k1 = GroupManager.computeDedupKey("g", "s", 100L, "hi");
        String k2 = GroupManager.computeDedupKey("g", "s", 100L, "hi");
        String k3 = GroupManager.computeDedupKey("g", "s", 101L, "hi");
        String k4 = GroupManager.computeDedupKey("g", "s", 100L, "hi!");
        assertEquals(k1, k2);
        assertNotEquals(k1, k3);
        assertNotEquals(k1, k4);
        assertFalse(k1.isEmpty());
        assertEquals(64, k1.length()); // sha-256 hex
    }

    @Test
    public void groupForDiscovery_newGroup() {
        Group g = GroupManager.groupForDiscovery(null, "id1", "Name", "triger-group-id1", 1000L);
        assertNotNull(g);
        assertEquals("id1", g.id);
        assertEquals("Name", g.name);
        assertEquals("triger-group-id1", g.topicId);
        assertEquals(1000L, g.createdAt);
    }

    @Test
    public void groupForDiscovery_existingSameName_noUpdate() {
        Group existing = new Group("id1", "Name", "triger-group-id1", 500L);
        Group g = GroupManager.groupForDiscovery(existing, "id1", "Name", "triger-group-id1", 2000L);
        assertNull(g);
    }

    @Test
    public void groupForDiscovery_existingNewName_updatesNameKeepsMeta() {
        Group existing = new Group("id1", "Old", "triger-group-id1", 500L);
        Group g = GroupManager.groupForDiscovery(existing, "id1", "New", "triger-group-id1", 2000L);
        assertNotNull(g);
        assertEquals("id1", g.id);
        assertEquals("New", g.name);
        assertEquals("triger-group-id1", g.topicId);
        assertEquals(500L, g.createdAt);
    }

    @Test
    public void groupForDiscovery_invalid_returnsNull() {
        assertNull(GroupManager.groupForDiscovery(null, "", "N", "t", 1L));
        assertNull(GroupManager.groupForDiscovery(null, "id", "N", "", 1L));
        assertNull(GroupManager.groupForDiscovery(null, null, "N", "t", 1L));
    }

    @Test
    public void fileOffer_buildAndParse_roundTrip() {
        String sha = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        String json = GroupManager.buildFileOfferJson(
                "g1", "msg-1", "peerA", "photo.png", 4096L, "image/png", sha);
        assertTrue(json.contains("\"type\":\"group_file_offer\""));
        assertTrue(json.contains("\"groupId\":\"g1\""));

        GroupManager.ParsedFileOffer offer = GroupManager.parseFileOffer(json);
        assertNotNull(offer);
        assertEquals("g1", offer.groupId);
        assertEquals("msg-1", offer.msgId);
        assertEquals("peerA", offer.senderId);
        assertEquals("photo.png", offer.name);
        assertEquals(4096L, offer.size);
        assertEquals("image/png", offer.mime);
        assertEquals(sha, offer.sha256);
    }

    @Test
    public void parseFileOffer_rejectsInvalid() {
        String sha = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        assertNull(GroupManager.parseFileOffer(null));
        assertNull(GroupManager.parseFileOffer("not json"));
        assertNull(GroupManager.parseFileOffer(
                "{\"type\":\"group_msg\",\"groupId\":\"g\",\"msgId\":\"m\",\"senderId\":\"s\",\"name\":\"n\",\"size\":1,\"sha256\":\"" + sha + "\"}"));
        assertNull(GroupManager.parseFileOffer(
                "{\"type\":\"group_file_offer\",\"groupId\":\"\",\"msgId\":\"m\",\"senderId\":\"s\",\"name\":\"n\",\"size\":1,\"sha256\":\"" + sha + "\"}"));
        assertNull(GroupManager.parseFileOffer(
                "{\"type\":\"group_file_offer\",\"groupId\":\"g\",\"msgId\":\"m\",\"senderId\":\"s\",\"name\":\"n\",\"size\":0,\"sha256\":\"" + sha + "\"}"));
        assertNull(GroupManager.parseFileOffer(
                "{\"type\":\"group_file_offer\",\"groupId\":\"g\",\"msgId\":\"m\",\"senderId\":\"s\",\"name\":\"n\",\"size\":1,\"sha256\":\"\"}"));
        assertNull(GroupManager.parseFileOffer(
                "{\"type\":\"group_file_offer\",\"groupId\":\"g\",\"msgId\":\"m\",\"senderId\":\"s\",\"name\":\"n\",\"size\":"
                        + (FileMessage.MAX_FILE_BYTES + 1L) + ",\"sha256\":\"" + sha + "\"}"));
    }

    @Test
    public void fileRequest_buildAndParse_roundTrip() {
        String json = GroupManager.buildFileRequestJson("msg-42", "group-7");
        assertTrue(json.contains("\"type\":\"file_request\""));

        GroupManager.ParsedFileRequest req = GroupManager.parseFileRequest(json);
        assertNotNull(req);
        assertEquals("msg-42", req.msgId);
        assertEquals("group-7", req.groupId);
    }

    @Test
    public void parseFileRequest_rejectsInvalid() {
        assertNull(GroupManager.parseFileRequest(null));
        assertNull(GroupManager.parseFileRequest("not json"));
        assertNull(GroupManager.parseFileRequest(
                "{\"type\":\"group_file_offer\",\"msgId\":\"m\",\"groupId\":\"g\"}"));
        assertNull(GroupManager.parseFileRequest(
                "{\"type\":\"file_request\",\"msgId\":\"\",\"groupId\":\"g\"}"));
        assertNull(GroupManager.parseFileRequest(
                "{\"type\":\"file_request\",\"msgId\":\"m\",\"groupId\":\"\"}"));
    }
}

