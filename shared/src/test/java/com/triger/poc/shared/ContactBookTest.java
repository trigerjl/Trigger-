package com.triger.poc.shared;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ContactBookTest {

    @Test
    public void findByUsernameIgnoresCaseAndTrims() {
        List<Contact> contacts = new ArrayList<>(
                Arrays.asList(new Contact("Alice", "peer1")));
        assertEquals("peer1", ContactBook.findByUsername(contacts, "  ALICE ").endpointId);
        assertNull(ContactBook.findByUsername(contacts, "bob"));
    }

    @Test
    public void findByEndpointTrims() {
        List<Contact> contacts = new ArrayList<>(
                Arrays.asList(new Contact("Alice", "peer1")));
        assertEquals("Alice", ContactBook.findByEndpoint(contacts, " peer1 ").username);
        assertNull(ContactBook.findByEndpoint(contacts, "peer2"));
    }

    @Test
    public void saveAddsNormalizedContact() {
        List<Contact> contacts = new ArrayList<>();
        assertEquals(ContactBook.SaveResult.ADDED,
                ContactBook.save(contacts, " Alice ", " peer1 ", 500));
        assertEquals(new Contact("Alice", "peer1"), contacts.get(0));
    }

    @Test
    public void saveRejectsUsernameOwnedByAnotherEndpoint() {
        List<Contact> contacts = new ArrayList<>(
                Arrays.asList(new Contact("Alice", "peer1")));
        assertEquals(ContactBook.SaveResult.DUPLICATE_USERNAME,
                ContactBook.save(contacts, "alice", "peer2", 500));
        assertEquals(1, contacts.size());
        assertEquals("peer1", contacts.get(0).endpointId);
    }

    @Test
    public void saveUpdatesSameEndpoint() {
        List<Contact> contacts = new ArrayList<>(
                Arrays.asList(new Contact("Alice", "peer1")));
        assertEquals(ContactBook.SaveResult.UPDATED,
                ContactBook.save(contacts, "Alicia", "peer1", 500));
        assertEquals(new Contact("Alicia", "peer1"), contacts.get(0));
    }

    @Test
    public void saveReturnsUnchangedForSamePair() {
        List<Contact> contacts = new ArrayList<>(
                Arrays.asList(new Contact("Alice", "peer1")));
        assertEquals(ContactBook.SaveResult.UNCHANGED,
                ContactBook.save(contacts, "Alice", "peer1", 500));
    }

    @Test
    public void saveDropsOldestWhenLimitReached() {
        List<Contact> contacts = new ArrayList<>(
                Arrays.asList(new Contact("Old", "peer1"), new Contact("New", "peer2")));
        assertEquals(ContactBook.SaveResult.ADDED,
                ContactBook.save(contacts, "Third", "peer3", 2));
        assertEquals(2, contacts.size());
        assertEquals("New", contacts.get(0).username);
        assertEquals("Third", contacts.get(1).username);
    }

    @Test
    public void saveRejectsInvalidInput() {
        List<Contact> contacts = new ArrayList<>();
        assertEquals(ContactBook.SaveResult.INVALID,
                ContactBook.save(contacts, "", "peer1", 500));
        assertEquals(ContactBook.SaveResult.INVALID,
                ContactBook.save(contacts, "Alice", "  ", 500));
        assertEquals(ContactBook.SaveResult.INVALID,
                ContactBook.save(null, "Alice", "peer1", 500));
    }
}
