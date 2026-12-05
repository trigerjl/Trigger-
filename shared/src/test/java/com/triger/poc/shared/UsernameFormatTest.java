package com.triger.poc.shared;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class UsernameFormatTest {

    @Test
    public void trimsAndReplacesLineBreaks() {
        assertEquals("Alice", UsernameFormat.normalize("  Alice  "));
        assertEquals("Alice Smith", UsernameFormat.normalize("Alice\nSmith"));
        assertEquals("Alice Smith", UsernameFormat.normalize("Alice\rSmith"));
        assertEquals("", UsernameFormat.normalize(null));
    }

    @Test
    public void capsAtMaxLength() {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < UsernameFormat.MAX_LENGTH + 10; i++) {
            builder.append('a');
        }

        assertEquals(UsernameFormat.MAX_LENGTH,
                UsernameFormat.normalize(builder.toString()).length());
    }
}
