package com.triger.poc

import android.content.Context
import android.text.TextUtils
import android.util.Log
import com.triger.poc.shared.EconomyConfig
import com.triger.poc.shared.Hashing
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.LinkedHashSet
import java.util.Locale

/**
 * Реферальная система без фиксированных выплат: пригласивший получает
 * процент от награды, которую приглашённый реально заработал в сети.
 * Нет активности — нет награды, поэтому структура не является пирамидой.
 */
object ReferralManager {

    private const val TAG = "ReferralManager"
    const val MAX_LEVEL = 3
    private const val SHORT_CODE_LENGTH = 10
    private const val BONUS_SCALE = 8

    private val LEVEL_PERCENT = doubleArrayOf(
        EconomyConfig.REFERRAL_L1_PERCENT,
        EconomyConfig.REFERRAL_L2_PERCENT,
        EconomyConfig.REFERRAL_L3_PERCENT
    )

    enum class LinkResult {
        SUCCESS,
        ALREADY_LINKED,
        SELF,
        INVALID_CODE,
        ERROR
    }

    class ReferralLink(
        @JvmField val level: Int,
        @JvmField val inviterId: String
    )

    class ReferralPayout(
        @JvmField val level: Int,
        @JvmField val inviterId: String,
        @JvmField val walletAddress: String,
        @JvmField val amount: Double
    )

    @JvmStatic
    fun levelPercent(level: Int): Double {
        return if (level in 1..MAX_LEVEL) LEVEL_PERCENT[level - 1] else 0.0
    }

    @JvmStatic
    fun calculateBonus(reward: Double, level: Int): Double {
        if (reward <= 0.0 || reward.isNaN() || reward.isInfinite()) {
            return 0.0
        }
        return reward * levelPercent(level)
    }

    /** Короткий стабильный хеш endpoint ID для отображения/ручного ввода. */
    @JvmStatic
    fun shortCode(endpointId: String?): String {
        val id = endpointId?.trim().orEmpty()
        if (id.isEmpty()) {
            return ""
        }
        return Hashing.sha256Hex(id).substring(0, SHORT_CODE_LENGTH).uppercase(Locale.US)
    }

    /**
     * Принимает полный endpoint ID или короткий код известного пира.
     * Короткий код нельзя разрешить для совершенно незнакомого endpoint ID,
     * поэтому для новых контактов используйте полный код.
     */
    @JvmStatic
    fun resolveReferralCode(context: Context?, rawCode: String?): String? {
        if (context == null) {
            return null
        }
        val value = rawCode?.trim().orEmpty()
        if (value.isEmpty()) {
            return null
        }
        if (IrohNode.isValidEndpointId(value)) {
            return value
        }
        val normalized = value.uppercase(Locale.US)
        if (normalized.length < 6) {
            return null
        }
        val candidates = LinkedHashSet<String>()
        try {
            candidates.addAll(IrohNode.getInstance().knownPeers)
        } catch (ignored: Throwable) {
            Log.w(TAG, "known peers unavailable", ignored)
        }
        try {
            candidates.addAll(IrohNode.getInstance().connectedPeers)
        } catch (ignored: Throwable) {
            Log.w(TAG, "connected peers unavailable", ignored)
        }
        for (peer in candidates) {
            if (peer.isNullOrEmpty()) {
                continue
            }
            if (shortCode(peer) == normalized) {
                return peer
            }
            if (normalized.length >= 8 && peer.startsWith(value, ignoreCase = true)) {
                return peer
            }
        }
        return null
    }

    @JvmStatic
    fun linkReferrer(context: Context?, inviteeId: String?, rawCode: String?): LinkResult {
        if (context == null) {
            return LinkResult.ERROR
        }
        val invitee = inviteeId?.trim().orEmpty()
        if (invitee.isEmpty()) {
            return LinkResult.ERROR
        }
        val value = rawCode?.trim().orEmpty()
        if (value.isEmpty()) {
            return LinkResult.INVALID_CODE
        }
        if (value.equals(shortCode(invitee), ignoreCase = true)) {
            return LinkResult.SELF
        }
        val inviter = resolveReferralCode(context, value) ?: return LinkResult.INVALID_CODE
        if (inviter == invitee) {
            return LinkResult.SELF
        }
        val db = ChatDatabase.getInstance(context)
        val existing = db.getReferral(invitee)
        if (existing != null) {
            return if (existing.inviterId == inviter) {
                LinkResult.SUCCESS
            } else {
                LinkResult.ALREADY_LINKED
            }
        }
        val inviterReferral = db.getReferral(inviter)
        val treeLevel = if (inviterReferral == null) {
            1
        } else {
            (inviterReferral.level + 1).coerceAtMost(MAX_LEVEL)
        }
        return if (db.saveReferral(inviter, invitee, treeLevel, System.currentTimeMillis())) {
            LinkResult.SUCCESS
        } else {
            LinkResult.ERROR
        }
    }

    /** Прямой пригласивший (ближайший уровень). */
    @JvmStatic
    fun getReferrer(context: Context?, inviteeId: String?): String? {
        if (context == null || inviteeId.isNullOrEmpty()) {
            return null
        }
        return ChatDatabase.getInstance(context).getReferral(inviteeId)?.inviterId
    }

    /** Цепочка пригласивших до 3 уровней: 10%, 3%, 1%. */
    @JvmStatic
    fun getReferralChain(context: Context?, inviteeId: String?): List<ReferralLink> {
        val result = ArrayList<ReferralLink>()
        if (context == null || inviteeId.isNullOrEmpty()) {
            return result
        }
        val db = ChatDatabase.getInstance(context)
        val seen = HashSet<String>()
        var current = inviteeId
        seen.add(current)
        for (level in 1..MAX_LEVEL) {
            val referral = db.getReferral(current) ?: break
            val inviter = referral.inviterId.trim()
            if (inviter.isEmpty() || !seen.add(inviter)) {
                break
            }
            result.add(ReferralLink(level, inviter))
            current = inviter
        }
        return result
    }

    /**
     * Выплачивает бонусы из фактической награды приглашённого.
     * Выплата идёт обычным подписанным переводом с кошелька приглашённого,
     * поэтому не создаёт дополнительную эмиссию и не обещает фиксированный доход.
     */
    @JvmStatic
    fun payReferrersForBlockReward(
        context: Context?,
        inviteeId: String?,
        reward: Double,
        blockHash: String?
    ): List<ReferralPayout> {
        val payouts = ArrayList<ReferralPayout>()
        if (context == null || inviteeId.isNullOrEmpty() || reward <= 0.0) {
            return payouts
        }
        var localWallet = ""
        try {
            localWallet = TransferManager.normalizeAddress(KeyManager.getOrCreateAddress(context))
        } catch (ignored: Throwable) {
            Log.w(TAG, "local wallet unavailable", ignored)
        }
        for (link in getReferralChain(context, inviteeId)) {
            val amount = calculateBonus(reward, link.level)
            if (amount <= 0.0) {
                continue
            }
            val wallet = TransferManager.normalizeAddress(
                ProfileManager.getPeerWalletAddress(link.inviterId)
            )
            if (!TransferManager.isValidAddress(wallet) || wallet == localWallet) {
                Log.w(TAG, "skip level " + link.level + " payout: wallet for "
                        + link.inviterId + " is unavailable or local")
                continue
            }
            val amountText = BigDecimal.valueOf(amount)
                .setScale(BONUS_SCALE, RoundingMode.DOWN)
                .stripTrailingZeros()
                .toPlainString()
            val memo = "Referral L" + link.level
            val result = try {
                TransferManager.sendReferralTransfer(context, wallet, amountText, memo)
            } catch (t: Throwable) {
                Log.w(TAG, "referral transfer failed", t)
                null
            }
            if (result != null && result.success) {
                payouts.add(ReferralPayout(link.level, link.inviterId, wallet, amount))
                Log.i(TAG, "Referral bonus L" + link.level + ": " + amountText
                        + " TRG to " + wallet + (if (blockHash.isNullOrEmpty()) "" else " (block $blockHash)"))
            } else {
                Log.w(TAG, "referral payout L" + link.level + " failed: "
                        + (result?.code ?: "") + " " + (result?.message ?: ""))
            }
        }
        return payouts
    }
}
