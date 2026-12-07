package com.triger.poc.shared;

/**
 * Явные правила жизненного цикла P2P-ордеров и эскроу-сделок.
 *
 * <p>Модуль не зависит от Android и используется как единый источник истины для
 * проверки переходов статусов. Повторная доставка того же события (idempotent
 * no-op) разрешена; из терминального статуса переход возможен только в себя,
 * поэтому повтор/запоздавшее сообщение не меняет итог сделки.</p>
 *
 * <h3>Order status transitions (см. OrderStatus)</h3>
 * <pre>
 * OPEN --&gt; MATCHED | CANCELLED
 * MATCHED --&gt; PAID | SETTLED | CANCELLED | REFUNDED
 * PAID --&gt; SETTLED | REFUNDED
 * SETTLED/FILLED/CANCELLED/REFUNDED: terminal (only self-transition allowed)
 * </pre>
 *
 * <h3>Dispute resolution final status</h3>
 * <ul>
 *   <li>releaseToBuyer == true  =&gt; {@link OrderStatus#SETTLED} (funds to buyer)</li>
 *   <li>releaseToBuyer == false =&gt; {@link OrderStatus#REFUNDED} (funds to seller)</li>
 * </ul>
 */
public final class TradeStateMachine {

    /** Статусы эскроу-сделки (совпадают с EscrowManager.STATUS_*). */
    public static final String ESCROW_PENDING = "PENDING";
    public static final String ESCROW_LOCKED = "ESCROW";
    public static final String ESCROW_COMPLETED = "COMPLETED";
    public static final String ESCROW_REFUNDED = "REFUNDED";

    private TradeStateMachine() {
    }

    // ---------------------------------------------------------------- orders

    /** Терминальные статусы ордера: дальше меняться не могут. */
    public static boolean isOrderTerminal(String status) {
        return OrderStatus.SETTLED.equals(status)
                || OrderStatus.CANCELLED.equals(status)
                || OrderStatus.REFUNDED.equals(status)
                || OrderStatus.FILLED.equals(status);
    }

    /**
     * Разрешён ли переход статуса ордера. Повтор текущего статуса разрешён
     * (идемпотентность), любой переход из терминального — только в себя.
     */
    public static boolean canTransitionOrder(String from, String to) {
        if (!OrderStatus.isValid(from) || !OrderStatus.isValid(to)) {
            return false;
        }
        if (from.equals(to)) {
            return true;
        }
        if (isOrderTerminal(from)) {
            return false;
        }
        switch (from) {
            case OrderStatus.OPEN:
                return OrderStatus.MATCHED.equals(to)
                        || OrderStatus.CANCELLED.equals(to);
            case OrderStatus.MATCHED:
                return OrderStatus.PAID.equals(to)
                        || OrderStatus.SETTLED.equals(to)
                        || OrderStatus.CANCELLED.equals(to)
                        || OrderStatus.REFUNDED.equals(to);
            case OrderStatus.PAID:
                return OrderStatus.SETTLED.equals(to)
                        || OrderStatus.REFUNDED.equals(to);
            default:
                return false;
        }
    }

    /**
     * Возвращает статус после применения входящего события.
     * Недопустимый/устаревший переход игнорируется и не откатывает текущий статус.
     */
    public static String mergeOrderStatus(String current, String incoming) {
        if (!OrderStatus.isValid(current)) {
            return OrderStatus.isValid(incoming) ? incoming : current;
        }
        if (!OrderStatus.isValid(incoming)) {
            return current;
        }
        return canTransitionOrder(current, incoming) ? incoming : current;
    }

    /**
     * Статус ордера после завершения сделки. Если у ордера остался
     * неисполненный объём, он возвращается в {@link OrderStatus#OPEN} и снова
     * доступен для матчинга. Терминальные ордера не переоткрываются и не
     * меняют итог при повторной доставке события.
     */
    public static String mergeOrderAfterDeal(String current, String incomingFinal,
                                             boolean hasRemaining) {
        if (!OrderStatus.isValid(current)) {
            return hasRemaining
                    ? OrderStatus.OPEN
                    : (OrderStatus.isValid(incomingFinal) ? incomingFinal : current);
        }
        if (hasRemaining) {
            return isOrderTerminal(current) ? current : OrderStatus.OPEN;
        }
        return mergeOrderStatus(current, incomingFinal);
    }

    // ---------------------------------------------------------------- escrow

    public static boolean isEscrowValid(String status) {
        return ESCROW_PENDING.equals(status)
                || ESCROW_LOCKED.equals(status)
                || ESCROW_COMPLETED.equals(status)
                || ESCROW_REFUNDED.equals(status);
    }

    public static boolean isEscrowTerminal(String status) {
        return ESCROW_COMPLETED.equals(status) || ESCROW_REFUNDED.equals(status);
    }

    public static boolean canTransitionEscrow(String from, String to) {
        if (!isEscrowValid(from) || !isEscrowValid(to)) {
            return false;
        }
        if (from.equals(to)) {
            return true;
        }
        if (isEscrowTerminal(from)) {
            return false;
        }
        switch (from) {
            case ESCROW_PENDING:
                return ESCROW_LOCKED.equals(to);
            case ESCROW_LOCKED:
                return ESCROW_COMPLETED.equals(to)
                        || ESCROW_REFUNDED.equals(to);
            default:
                return false;
        }
    }

    public static String mergeEscrowStatus(String current, String incoming) {
        if (!isEscrowValid(current)) {
            return isEscrowValid(incoming) ? incoming : current;
        }
        if (!isEscrowValid(incoming)) {
            return current;
        }
        return canTransitionEscrow(current, incoming) ? incoming : current;
    }

    /** Авто-возврат по таймауту допустим только для средств, реально лежащих в эскроу. */
    public static boolean canExpireEscrow(String status) {
        return ESCROW_LOCKED.equals(status);
    }

    /** true, если срок сделки истёк и её можно закрыть автоматически. */
    public static boolean isExpired(long deadline, long now) {
        return deadline > 0L && now >= deadline;
    }

    /**
     * Итоговый статус ордеров при решении спора: возврат покупателю завершает
     * сделку, возврат продавцу — возврат средств.
     */
    public static String disputeResolutionStatus(boolean releaseToBuyer) {
        return releaseToBuyer ? OrderStatus.SETTLED : OrderStatus.REFUNDED;
    }

    // ------------------------------------------------------- exchange requests

    public static final String REQUEST_PENDING = "PENDING";
    public static final String REQUEST_PAID = "PAID";
    public static final String REQUEST_CONFIRMED = "CONFIRMED";
    public static final String REQUEST_CANCELLED = "CANCELLED";

    public static boolean isRequestValid(String status) {
        return REQUEST_PENDING.equals(status)
                || REQUEST_PAID.equals(status)
                || REQUEST_CONFIRMED.equals(status)
                || REQUEST_CANCELLED.equals(status);
    }

    public static boolean isRequestTerminal(String status) {
        return REQUEST_CONFIRMED.equals(status) || REQUEST_CANCELLED.equals(status);
    }

    /**
     * Статусы заявки обменника: из PENDING можно отметить оплату, подтвердить
     * получение или отменить; из PAID — только подтвердить или отменить.
     * CONFIRMED/CANCELLED терминальны, повтор того же статуса идемпотентен.
     */
    public static boolean canTransitionRequest(String from, String to) {
        if (!isRequestValid(from) || !isRequestValid(to)) {
            return false;
        }
        if (from.equals(to)) {
            return true;
        }
        if (isRequestTerminal(from)) {
            return false;
        }
        switch (from) {
            case REQUEST_PENDING:
                return REQUEST_PAID.equals(to)
                        || REQUEST_CONFIRMED.equals(to)
                        || REQUEST_CANCELLED.equals(to);
            case REQUEST_PAID:
                return REQUEST_CONFIRMED.equals(to)
                        || REQUEST_CANCELLED.equals(to);
            default:
                return false;
        }
    }

    public static String mergeRequestStatus(String current, String incoming) {
        if (!isRequestValid(current)) {
            return isRequestValid(incoming) ? incoming : current;
        }
        if (!isRequestValid(incoming)) {
            return current;
        }
        return canTransitionRequest(current, incoming) ? incoming : current;
    }
}
