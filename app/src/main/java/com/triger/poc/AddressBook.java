package com.triger.poc;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import com.triger.poc.shared.Contact;
import com.triger.poc.shared.ContactBook;
import com.triger.poc.shared.UsernameFormat;

import java.util.ArrayList;
import java.util.List;

/**
 * Локальная адресная книга: ник → Endpoint ID.
 *
 * Пары сохраняются после получения профиля пира. Ник уникален без учёта
 * регистра: новый Endpoint ID не может перезаписать уже известный контакт
 * с тем же ником (защита от подмены при повторном подключении).
 */
public final class AddressBook {

    public static final String PREFS_NAME = "triger_contacts";
    private static final String TAG = "AddressBook";
    private static final String KEY_CONTACTS = "contacts";
    private static final int MAX_CONTACTS = 500;

    private AddressBook() {
    }

    /**
     * Сохраняет пару ник → Endpoint ID. Если ник уже закреплён за другим
     * Endpoint ID, запись не перезаписывается.
     */
    public static void saveContact(Context context, String username, String endpointId) {
        if (context == null) {
            return;
        }
        List<Contact> contacts = load(context);
        ContactBook.SaveResult result =
                ContactBook.save(contacts, username, endpointId, MAX_CONTACTS);
        if (result == ContactBook.SaveResult.DUPLICATE_USERNAME) {
            String id = endpointId == null ? "" : endpointId.trim();
            Log.w(TAG, "username already belongs to another endpoint; "
                    + "ignoring update for " + id);
            return;
        }
        if (result == ContactBook.SaveResult.ADDED
                || result == ContactBook.SaveResult.UPDATED) {
            persist(context, contacts);
        }
    }

    /** Поиск контакта по нику без учёта регистра. */
    public static Contact findByUsername(Context context, String username) {
        if (context == null) {
            return null;
        }
        return ContactBook.findByUsername(load(context), username);
    }

    /** Ник, сохранённый для Endpoint ID (пусто, если контакта нет). */
    public static String getUsername(Context context, String endpointId) {
        if (context == null) {
            return "";
        }
        Contact contact = ContactBook.findByEndpoint(load(context), endpointId);
        return contact == null ? "" : contact.username;
    }

    private static List<Contact> load(Context context) {
        List<Contact> contacts = new ArrayList<>();
        try {
            SharedPreferences prefs =
                    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String raw = prefs.getString(KEY_CONTACTS, "");
            if (raw == null || raw.isEmpty()) {
                return contacts;
            }
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.optJSONObject(i);
                if (obj == null) {
                    continue;
                }
                String username = normalizeUsername(obj.optString("username", ""));
                String endpointId = obj.optString("endpointId", "").trim();
                if (!username.isEmpty() && !endpointId.isEmpty()) {
                    contacts.add(new Contact(username, endpointId));
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "failed to load contacts: " + t);
        }
        return contacts;
    }

    private static void persist(Context context, List<Contact> contacts) {
        try {
            JSONArray array = new JSONArray();
            for (Contact contact : contacts) {
                JSONObject obj = new JSONObject();
                obj.put("username", contact.username);
                obj.put("endpointId", contact.endpointId);
                array.put(obj);
            }
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_CONTACTS, array.toString())
                    .apply();
        } catch (Throwable t) {
            Log.w(TAG, "failed to persist contacts: " + t);
        }
    }

    private static String normalizeUsername(String raw) {
        return UsernameFormat.normalize(raw);
    }
}
