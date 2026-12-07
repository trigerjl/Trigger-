package com.triger.poc.shared;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

public class ProtocolJsonTest {

    @Test
    public void requiredFieldsAreUnique() {
        assertUnique(ProtocolJson.Block.REQUIRED);
        assertUnique(ProtocolJson.Transfer.REQUIRED);
        assertUnique(ProtocolJson.ExchangeOffer.REQUIRED);
        assertUnique(ProtocolJson.ExchangeOrder.REQUIRED);
        assertUnique(ProtocolJson.ExchangeRequest.REQUIRED);
        assertUnique(ProtocolJson.News.REQUIRED);
    }

    @Test
    public void schemasContainRequiredFields() throws Exception {
        assertSchemaContains("block.schema.json", ProtocolJson.Block.REQUIRED);
        assertSchemaContains("transfer.schema.json", ProtocolJson.Transfer.REQUIRED);
        assertSchemaContains("exchange-offer.schema.json",
                ProtocolJson.ExchangeOffer.REQUIRED);
        assertSchemaContains("exchange-order.schema.json",
                ProtocolJson.ExchangeOrder.REQUIRED);
        assertSchemaContains("exchange-request.schema.json",
                ProtocolJson.ExchangeRequest.REQUIRED);
        assertSchemaContains("news.schema.json", ProtocolJson.News.REQUIRED);
    }

    @Test
    public void blockUsesLegacySnakeCaseValidatorFields() {
        assertEquals("validator_device_id", ProtocolJson.Block.VALIDATOR_DEVICE_ID);
        assertEquals("validator_sim_hash", ProtocolJson.Block.VALIDATOR_SIM_HASH);
    }

    private static void assertUnique(String[] fields) {
        Set<String> seen = new HashSet<>();
        for (String field : fields) {
            assertTrue("duplicate field " + field, seen.add(field));
        }
    }

    private static void assertSchemaContains(String name, String[] required)
            throws Exception {
        InputStream input = ProtocolJsonTest.class.getClassLoader()
                .getResourceAsStream("protocol/" + name);
        assertNotNull("missing schema " + name, input);
        StringBuilder text = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(input, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                text.append(line).append('\n');
            }
        }
        String schema = text.toString();
        for (String field : required) {
            assertTrue(name + " missing " + field,
                    schema.contains("\"" + field + "\""));
        }
    }
}
