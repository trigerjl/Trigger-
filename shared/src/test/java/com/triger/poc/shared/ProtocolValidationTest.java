package com.triger.poc.shared;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ProtocolValidationTest {

    private static final String TRANSFER_LEGACY = "{"
            + "\"type\":\"TRANSFER\",\"id\":\"tx1\",\"from\":\"0xa\",\"to\":\"0xb\","
            + "\"amount\":\"1.0\",\"fee\":\"0.01\",\"timestamp\":1,"
            + "\"sigR\":\"r\",\"sigS\":\"s\",\"sigV\":27}";

    @Test
    public void messageWithoutVersionIsAcceptedAsLegacy() {
        ProtocolValidation.Result result = ProtocolValidation.validate(
                TRANSFER_LEGACY, ProtocolJson.Transfer.REQUIRED);
        assertTrue(result.accepted());
        assertEquals(ProtocolValidation.Code.LEGACY, result.code);
    }

    @Test
    public void supportedVersionIsAccepted() {
        String json = "{\"v\":" + ProtocolVersion.CURRENT + ",\"id\":\"1\",\"text\":\"hi\"}";
        ProtocolValidation.Result result = ProtocolValidation.validate(json);
        assertTrue(result.accepted());
        assertEquals(ProtocolValidation.Code.VERSIONED, result.code);
        assertEquals(ProtocolVersion.CURRENT, result.version);
    }

    @Test
    public void legacyVersionConstantIsStillSupported() {
        String json = "{\"v\":" + ProtocolVersion.LEGACY + ",\"id\":\"1\",\"text\":\"hi\"}";
        assertTrue(ProtocolValidation.validate(json).accepted());
    }

    @Test
    public void unsupportedVersionIsRejected() {
        String json = "{\"v\":" + (ProtocolVersion.MAX_SUPPORTED + 1)
                + ",\"id\":\"1\",\"text\":\"hi\"}";
        ProtocolValidation.Result result = ProtocolValidation.validate(json);
        assertFalse(result.accepted());
        assertEquals(ProtocolValidation.Code.UNSUPPORTED_VERSION, result.code);
    }

    @Test
    public void nonNumericVersionIsRejected() {
        ProtocolValidation.Result result = ProtocolValidation.validate(
                "{\"v\":\"2\",\"id\":\"1\",\"text\":\"hi\"}");
        assertFalse(result.accepted());
        assertEquals(ProtocolValidation.Code.INVALID_VERSION, result.code);
    }

    @Test
    public void versionedMessageMustContainRequiredFields() {
        String json = "{\"v\":" + ProtocolVersion.CURRENT + ",\"type\":\"TRANSFER\"}";
        ProtocolValidation.Result result = ProtocolValidation.validate(
                json, ProtocolJson.Transfer.REQUIRED);
        assertFalse(result.accepted());
        assertEquals(ProtocolValidation.Code.MISSING_FIELD, result.code);
        assertEquals(ProtocolJson.Transfer.ID, result.field);
    }

    @Test
    public void emptyStringCountsAsMissingRequiredField() {
        String json = "{\"v\":" + ProtocolVersion.CURRENT
                + ",\"type\":\"NEWS_BROADCAST\",\"id\":\"1\",\"authorAddress\":\"0xa\","
                + "\"text\":\"\",\"timestamp\":1,\"signature\":\"s\"}";
        ProtocolValidation.Result result = ProtocolValidation.validate(
                json, ProtocolJson.News.REQUIRED);
        assertEquals(ProtocolValidation.Code.MISSING_FIELD, result.code);
        assertEquals(ProtocolJson.News.TEXT, result.field);
    }

    @Test
    public void legacyMessageSkipsRequiredFieldChecks() {
        assertTrue(ProtocolValidation.validate(
                "{\"anything\":true}", ProtocolJson.Transfer.REQUIRED).accepted());
    }

    @Test
    public void emptyPayloadIsRejected() {
        assertEquals(ProtocolValidation.Code.INVALID_JSON,
                ProtocolValidation.validate(null).code);
        assertEquals(ProtocolValidation.Code.INVALID_JSON,
                ProtocolValidation.validate("   ").code);
    }

    @Test
    public void prefixMappingTargetsKnownMessageTypes() {
        assertEquals(ProtocolJson.Transfer.REQUIRED, ProtocolValidation
                .requiredFieldsFor(WireProtocol.TRANSFER));
        assertEquals(ProtocolJson.ExchangeOffer.REQUIRED, ProtocolValidation
                .requiredFieldsFor(WireProtocol.P2P_EXCHANGE));
        assertEquals(ProtocolJson.ExchangeRequest.REQUIRED, ProtocolValidation
                .requiredFieldsFor(WireProtocol.P2P_EXCHANGE_REQUEST));
        assertEquals(ProtocolJson.ExchangeOrder.REQUIRED, ProtocolValidation
                .requiredFieldsFor(WireProtocol.P2P_ORDER));
        assertEquals(ProtocolJson.ExchangeOrder.REQUIRED, ProtocolValidation
                .requiredFieldsFor(WireProtocol.P2P_EXCHANGE_ORDER));
        assertEquals(ProtocolJson.News.REQUIRED, ProtocolValidation
                .requiredFieldsFor(WireProtocol.NEWS_BROADCAST));
        assertEquals(null, ProtocolValidation.requiredFieldsFor(WireProtocol.CHAT_MESSAGE));
    }

    @Test
    public void jsonObjectDetectionIgnoresLeadingWhitespace() {
        assertTrue(ProtocolValidation.isJsonObject(" \n\t{\"v\":2}"));
        assertFalse(ProtocolValidation.isJsonObject("__triger_msg__{}"));
        assertFalse(ProtocolValidation.isJsonObject(null));
    }
}
