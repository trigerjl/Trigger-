package com.triger.poc.shared;

import java.util.List;

/** Правила локальной адресной книги: уникальный ник, поиск, ограничение размера. */
public final class ContactBook {

    private ContactBook() {
    }

    public enum SaveResult {
        INVALID,
        UNCHANGED,
        ADDED,
        UPDATED,
        DUPLICATE_USERNAME
    }

    public static Contact findByUsername(List<Contact> contacts, String username) {
        String name = UsernameFormat.normalize(username);
        if (contacts == null || name.isEmpty()) {
            return null;
        }
        for (Contact contact : contacts) {
            if (contact != null && contact.username.equalsIgnoreCase(name)) {
                return contact;
            }
        }
        return null;
    }

    public static Contact findByEndpoint(List<Contact> contacts, String endpointId) {
        String id = endpointId == null ? "" : endpointId.trim();
        if (contacts == null || id.isEmpty()) {
            return null;
        }
        for (Contact contact : contacts) {
            if (contact != null && contact.endpointId.equals(id)) {
                return contact;
            }
        }
        return null;
    }

    /**
     * Добавляет или обновляет контакт. Ник не может быть перехвачен другим
     * Endpoint ID; при переполнении удаляется самая старая запись.
     */
    public static SaveResult save(List<Contact> contacts, String username,
                                  String endpointId, int maxContacts) {
        if (contacts == null) {
            return SaveResult.INVALID;
        }
        String name = UsernameFormat.normalize(username);
        String id = endpointId == null ? "" : endpointId.trim();
        if (name.isEmpty() || id.isEmpty()) {
            return SaveResult.INVALID;
        }

        int endpointIndex = -1;
        for (int i = 0; i < contacts.size(); i++) {
            Contact contact = contacts.get(i);
            if (contact != null && contact.endpointId.equals(id)) {
                endpointIndex = i;
                break;
            }
        }
        if (endpointIndex >= 0 && contacts.get(endpointIndex).username.equals(name)) {
            return SaveResult.UNCHANGED;
        }

        for (Contact contact : contacts) {
            if (contact != null && !contact.endpointId.equals(id)
                    && contact.username.equalsIgnoreCase(name)) {
                return SaveResult.DUPLICATE_USERNAME;
            }
        }

        if (endpointIndex >= 0) {
            contacts.set(endpointIndex, new Contact(name, id));
            return SaveResult.UPDATED;
        }

        if (maxContacts > 0 && contacts.size() >= maxContacts) {
            contacts.remove(0);
        }
        contacts.add(new Contact(name, id));
        return SaveResult.ADDED;
    }
}
