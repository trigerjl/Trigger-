package com.triger.poc.shared;

/**
 * Общие имена JSON-полей сетевого протокола Triger.
 *
 * Модуль {@code :shared} не зависит от Android/org.json, поэтому здесь только
 * строковые константы и списки обязательных полей. Те же имена используются
 * в JSON Schema из {@code shared/src/main/resources/protocol/} и должны
 * совпадать с iOS-реализацией.
 */
public final class ProtocolJson {

    private ProtocolJson() {
    }

    public static final String TYPE = "type";
    public static final String TIMESTAMP = "timestamp";
    public static final String SIGNATURE = "signature";
    public static final String HASH = "hash";
    public static final String VALIDATOR = "validator";

    /** Блок цепочки. */
    public static final class Block {
        public static final String INDEX = "index";
        public static final String PREV_HASH = "prevHash";
        public static final String TIMESTAMP = ProtocolJson.TIMESTAMP;
        public static final String VALIDATOR = ProtocolJson.VALIDATOR;
        public static final String VALIDATOR_DEVICE_ID = "validator_device_id";
        public static final String VALIDATOR_SIM_HASH = "validator_sim_hash";
        public static final String DATA = "data";
        public static final String HASH = ProtocolJson.HASH;
        public static final String SIGNATURE = ProtocolJson.SIGNATURE;

        public static final String[] REQUIRED = {
                INDEX, PREV_HASH, TIMESTAMP, VALIDATOR, DATA, HASH, SIGNATURE
        };

        private Block() {
        }
    }

    /** Перевод TRG. */
    public static final class Transfer {
        public static final String TYPE_VALUE = "TRANSFER";
        public static final String TYPE = ProtocolJson.TYPE;
        public static final String ID = "id";
        public static final String FROM = "from";
        public static final String TO = "to";
        public static final String AMOUNT = "amount";
        public static final String FEE = "fee";
        public static final String TIMESTAMP = ProtocolJson.TIMESTAMP;
        public static final String MEMO = "memo";
        public static final String SIG_R = "sigR";
        public static final String SIG_S = "sigS";
        public static final String SIG_V = "sigV";

        public static final String[] REQUIRED = {
                TYPE, ID, FROM, TO, AMOUNT, FEE, TIMESTAMP, SIG_R, SIG_S, SIG_V
        };

        private Transfer() {
        }
    }

    /** Сообщение чата (внутри WireProtocol.CHAT_MESSAGE). */
    public static final class Chat {
        public static final String ID = "id";
        public static final String TEXT = "text";
        public static final String TYPE = ProtocolJson.TYPE;
        public static final String AUDIO = "audio";
        public static final String REPLY_TO = "replyTo";
        public static final String REPLY_PREVIEW = "replyPreview";
        public static final String TYPE_TEXT = "text";
        public static final String TYPE_AUDIO = "audio";

        private Chat() {
        }
    }

    /** Объявление P2P-обмена. */
    public static final class ExchangeOffer {
        public static final String TYPE_VALUE = "P2P_EXCHANGE_OFFER";
        public static final String TYPE = ProtocolJson.TYPE;
        public static final String ID = "id";
        public static final String CREATOR_ADDRESS = "creatorAddress";
        public static final String CREATOR_NICKNAME = "creatorNickname";
        public static final String OFFER_TYPE = "offerType";
        public static final String AMOUNT_TRG = "amountTRG";
        public static final String PRICE_FIAT = "priceFiat";
        public static final String CURRENCY = "currency";
        public static final String PAYMENT_METHOD = "paymentMethod";
        public static final String PAYMENT_DETAILS = "paymentDetails";
        public static final String ESCROW_ADDRESS = "escrowAddress";
        public static final String TIMESTAMP = ProtocolJson.TIMESTAMP;
        public static final String SIGNATURE = ProtocolJson.SIGNATURE;
        public static final String VALIDATOR = ProtocolJson.VALIDATOR;
        public static final String HASH = ProtocolJson.HASH;

        public static final String[] REQUIRED = {
                TYPE, ID, CREATOR_ADDRESS, OFFER_TYPE, AMOUNT_TRG, PRICE_FIAT,
                CURRENCY, PAYMENT_METHOD, ESCROW_ADDRESS, TIMESTAMP, SIGNATURE
        };

        private ExchangeOffer() {
        }
    }

    /** P2P-ордер. */
    public static final class ExchangeOrder {
        public static final String TYPE_VALUE = "P2P_EXCHANGE_ORDER";
        public static final String TYPE = ProtocolJson.TYPE;
        public static final String ID = "id";
        public static final String CREATOR_ADDRESS = "creatorAddress";
        public static final String CREATOR_NICKNAME = "creatorNickname";
        public static final String ORDER_TYPE = "orderType";
        public static final String AMOUNT_TRG = "amountTRG";
        public static final String REMAINING_TRG = "remainingTRG";
        public static final String PRICE_FIAT = "priceFiat";
        public static final String CURRENCY = "currency";
        public static final String PAYMENT_METHOD = "paymentMethod";
        public static final String PAYMENT_DETAILS = "paymentDetails";
        public static final String TIMESTAMP = ProtocolJson.TIMESTAMP;
        public static final String STATUS = "status";
        public static final String ESCROW_ADDRESS = "escrowAddress";
        public static final String ESCROW_AMOUNT_TEXT = "escrowAmountText";
        public static final String DEAL_ID = "dealId";
        public static final String DEAL_AMOUNT_TEXT = "dealAmountText";
        public static final String DEAL_PRICE_TEXT = "dealPriceText";
        public static final String COUNTERPARTY_ADDRESS = "counterpartyAddress";
        public static final String SIGNATURE = ProtocolJson.SIGNATURE;
        public static final String PAID_AT = "paidAt";
        public static final String IS_MARKET_MAKER = "isMarketMaker";
        public static final String VALIDATOR = ProtocolJson.VALIDATOR;
        public static final String HASH = ProtocolJson.HASH;

        public static final String[] REQUIRED = {
                TYPE, ID, CREATOR_ADDRESS, ORDER_TYPE, AMOUNT_TRG, REMAINING_TRG,
                PRICE_FIAT, CURRENCY, PAYMENT_METHOD, TIMESTAMP, STATUS, SIGNATURE
        };

        private ExchangeOrder() {
        }
    }

    /** Заявка на P2P-обмен. */
    public static final class ExchangeRequest {
        public static final String TYPE_VALUE = "P2P_EXCHANGE_REQUEST";
        public static final String TYPE = ProtocolJson.TYPE;
        public static final String ID = "id";
        public static final String OFFER_ID = "offerId";
        public static final String REQUEST_TYPE = "requestType";
        public static final String BUYER_ADDRESS = "buyerAddress";
        public static final String SELLER_ADDRESS = "sellerAddress";
        public static final String AMOUNT_TRG = "amountTRG";
        public static final String PRICE_FIAT = "priceFiat";
        public static final String CURRENCY = "currency";
        public static final String PAYMENT_METHOD = "paymentMethod";
        public static final String PAYMENT_DETAILS = "paymentDetails";
        public static final String ESCROW_ADDRESS = "escrowAddress";
        public static final String TIMESTAMP = ProtocolJson.TIMESTAMP;
        public static final String SIGNATURE = ProtocolJson.SIGNATURE;
        public static final String VALIDATOR = ProtocolJson.VALIDATOR;
        public static final String HASH = ProtocolJson.HASH;

        public static final String[] REQUIRED = {
                TYPE, ID, OFFER_ID, REQUEST_TYPE, BUYER_ADDRESS, SELLER_ADDRESS,
                AMOUNT_TRG, PRICE_FIAT, CURRENCY, PAYMENT_METHOD, ESCROW_ADDRESS,
                TIMESTAMP, SIGNATURE
        };

        private ExchangeRequest() {
        }
    }

    /** Новость сети. */
    public static final class News {
        public static final String TYPE_VALUE = "NEWS_BROADCAST";
        public static final String TYPE = ProtocolJson.TYPE;
        public static final String ID = "id";
        public static final String AUTHOR_ADDRESS = "authorAddress";
        public static final String AUTHOR_NICKNAME = "authorNickname";
        public static final String TEXT = "text";
        public static final String TIMESTAMP = ProtocolJson.TIMESTAMP;
        public static final String SIGNATURE = ProtocolJson.SIGNATURE;
        public static final String VALIDATOR = ProtocolJson.VALIDATOR;
        public static final String HASH = ProtocolJson.HASH;

        public static final String[] REQUIRED = {
                TYPE, ID, AUTHOR_ADDRESS, TEXT, TIMESTAMP, SIGNATURE
        };

        private News() {
        }
    }

    /** HELLO-профиль узла. */
    public static final class Profile {
        public static final String TYPE_VALUE = "HELLO";
        public static final String TYPE = ProtocolJson.TYPE;
        public static final String VERSION = "v";
        public static final String ENDPOINT_ID = "endpointId";
        public static final String DEVICE_ID = "deviceId";
        public static final String STRONG_BOX = "strongBox";
        public static final String USERNAME = "username";
        public static final String WALLET_ADDRESS = "walletAddress";
        public static final String FRAME = "frame";
        public static final String AVATAR = "avatar";

        private Profile() {
        }
    }

    /** Ответ синхронизации цепочки. */
    public static final class ChainSync {
        public static final String HEIGHT = "height";
        public static final String LAST_HASH = "lastHash";
        public static final String BLOCKS = "blocks";
        public static final String VALIDATORS = "validators";

        private ChainSync() {
        }
    }
}
