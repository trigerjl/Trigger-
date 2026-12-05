package com.triger.poc.shared;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Префиксы сообщений P2P-протокола TRG (общий контракт Android/iOS). */
public final class WireProtocol {

    public static final String SEARCH_REQUEST = "__triger_search_req__";
    public static final String SEARCH_RESPONSE = "__triger_search_res__";
    public static final String CHAT_MESSAGE = "__triger_msg__";
    public static final String READ_RECEIPT = "__triger_read_receipt__";
    public static final String TYPING_START = "__triger_typing_start__";
    public static final String TYPING_STOP = "__triger_typing_stop__";
    public static final String PING = "__triger_ping__";
    public static final String PONG = "__triger_pong__";
    public static final String GET_BLOCK_REQUEST = "__triger_get_block_req__";
    public static final String TRANSFER = "__triger_transfer__";

    public static final String MARKET_ITEM = "MARKET_ITEM:";
    public static final String NEWS_BROADCAST = "NEWS_BROADCAST:";
    public static final String MARKET_MAKER_REQUEST = "MARKET_MAKER_REQ:";
    public static final String MARKET_MAKER_RESPONSE = "MARKET_MAKER_RESP:";
    public static final String P2P_EXCHANGE = "P2P_EXCHANGE:";
    public static final String P2P_EXCHANGE_REQUEST = "P2P_EXCHANGE_REQUEST:";
    public static final String P2P_EXCHANGE_STATUS = "P2P_EXCHANGE_STATUS:";
    public static final String P2P_EXCHANGE_REMOVE = "P2P_EXCHANGE_REMOVE:";
    public static final String P2P_ORDER = "P2P_ORDER:";
    public static final String P2P_EXCHANGE_ORDER = "P2P_EXCHANGE_ORDER:";
    public static final String P2P_EXCHANGE_ORDER_STATUS = "P2P_EXCHANGE_ORDER_STATUS:";
    public static final String P2P_DISPUTE = "P2P_DISPUTE:";
    public static final String P2P_DISPUTE_VOTE = "P2P_DISPUTE_VOTE:";
    public static final String P2P_DISPUTE_STATUS = "P2P_DISPUTE_STATUS:";
    public static final String PRICE_UPDATE = "PRICE_UPDATE:";

    public static final List<String> ALL = Collections.unmodifiableList(Arrays.asList(
            SEARCH_REQUEST, SEARCH_RESPONSE, CHAT_MESSAGE, READ_RECEIPT,
            TYPING_START, TYPING_STOP, PING, PONG, GET_BLOCK_REQUEST, TRANSFER,
            MARKET_ITEM, NEWS_BROADCAST, MARKET_MAKER_REQUEST, MARKET_MAKER_RESPONSE,
            P2P_EXCHANGE, P2P_EXCHANGE_REQUEST, P2P_EXCHANGE_STATUS, P2P_EXCHANGE_REMOVE,
            P2P_ORDER, P2P_EXCHANGE_ORDER, P2P_EXCHANGE_ORDER_STATUS,
            P2P_DISPUTE, P2P_DISPUTE_VOTE, P2P_DISPUTE_STATUS, PRICE_UPDATE));

    private WireProtocol() {
    }
}
