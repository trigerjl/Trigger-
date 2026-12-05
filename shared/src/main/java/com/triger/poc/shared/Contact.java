package com.triger.poc.shared;

import java.util.Objects;

/** Пара ник → Endpoint ID для адресной книги. */
public final class Contact {

    public final String username;
    public final String endpointId;

    public Contact(String username, String endpointId) {
        this.username = username == null ? "" : username;
        this.endpointId = endpointId == null ? "" : endpointId;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Contact)) {
            return false;
        }
        Contact contact = (Contact) other;
        return username.equals(contact.username) && endpointId.equals(contact.endpointId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(username, endpointId);
    }

    @Override
    public String toString() {
        return username + " -> " + endpointId;
    }
}
