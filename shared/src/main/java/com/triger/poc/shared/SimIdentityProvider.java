package com.triger.poc.shared;

/**
 * Абстракция идентичности SIM-карты.
 * Android: TelephonyManager (ICCID). iOS: fallback через identifierForVendor.
 */
public interface SimIdentityProvider {

    /** Хэш/идентификатор SIM, либо пустая строка, если недоступен. */
    String getSimHash();
}
