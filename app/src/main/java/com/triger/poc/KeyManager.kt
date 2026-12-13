package com.triger.poc

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.util.Log
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import org.json.JSONObject
import org.web3j.crypto.Bip32ECKeyPair
import org.web3j.crypto.ECKeyPair
import org.web3j.crypto.Keys
import org.web3j.crypto.MnemonicUtils
import java.math.BigDecimal
import java.math.BigInteger
import java.security.SecureRandom
import java.util.Collections
import java.util.HashMap
import java.util.Locale

object KeyManager {

    private const val PREFS_NAME = "triger_prefs"
    private const val KEY_ADDRESS = "address"
    private const val KEY_PRIVATE_KEY = "private_key"
    private const val KEY_MNEMONIC = "mnemonic"
    private const val KEY_LOCAL_BALANCE = "local_balance"
    private const val KEY_TOTAL_BLOCKS_SIGNED = "total_blocks_signed"
    private val BALANCE_LOCK = Any()

    private val SECP256K1_ORDER = BigInteger(
        "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEBAAEDCE6AF48A03BBFD25E8CD0364141", 16
    )

    private val SECRET_MIGRATION_LOCK = Any()
    private val ADDRESS_CREATION_LOCK = Any()

    /**
     * Читает секрет из шифрованного хранилища. Если зашифрованная копия
     * отсутствует, безопасно мигрирует legacy-plaintext-значение. При любой
     * ошибке Keystore возвращает legacy-значение для чтения, не удаляя его и
     * не записывая новые plaintext-секреты.
     *
     * Миграция секрета для заданного ключа сериализована локом
     * [SECRET_MIGRATION_LOCK] в пределах процесса, чтобы уменьшить
     * гонки между потоками при чтении/переносе из legacy-prefs. Параллельный
     * [recoverAccount] может всё ещё пересекаться по времени — см.
     * P0.2 в `AUDIT.md`.
     */
    private fun readSecret(context: Context, key: String): String {
        val plain = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val secure = SecurePrefs.get(context)
        if (secure == null) {
            return safeString(plain, key)
        }
        synchronized(SECRET_MIGRATION_LOCK) {
            try {
                val encrypted = secure.getString(key, "")
                if (encrypted != null && encrypted.isNotEmpty()) {
                    removeLegacySecretLocked(plain, key)
                    return encrypted
                }
            } catch (t: Throwable) {
                Log.w(
                    "KeyManager",
                    "secure read failed for $key; using legacy plaintext", t
                )
                return safeString(plain, key)
            }
            val legacy = safeString(plain, key)
            if (legacy.isEmpty()) {
                return ""
            }
            try {
                // Сначала синхронно фиксируем копию в Keystore-хранилище и только
                // после успешной записи удаляем plaintext. apply() здесь опасен:
                // при падении процесса секрет можно потерять. Пустое значение в
                // secure-хранилище (например, после неудачной записи) не считается
                // валидным — перезаписываем его legacy-копией.
                if (!secure.edit().putString(key, legacy).commit()) {
                    Log.w(
                        "KeyManager",
                        "secret migration failed for $key; keeping legacy copy"
                    )
                    return legacy
                }
                plain.edit().remove(key).commit()
            } catch (t: Throwable) {
                // Keystore может стать недоступен уже после инициализации. В этом
                // случае legacy-копию не удаляем и не роняем приложение.
                Log.w(
                    "KeyManager",
                    "secret migration failed for $key; keeping legacy copy", t
                )
                return legacy
            }
            return legacy
        }
    }

    private fun removeLegacySecretLocked(plain: SharedPreferences, key: String) {
        try {
            if (plain.contains(key)) {
                plain.edit().remove(key).commit()
            }
        } catch (t: Throwable) {
            Log.w("KeyManager", "failed to remove legacy secret $key", t)
        }
    }

    private fun safeString(prefs: SharedPreferences, key: String): String {
        try {
            val value = prefs.getString(key, "")
            return value ?: ""
        } catch (t: Throwable) {
            return ""
        }
    }

    /** Шифрованное хранилище для записи новых секретов. */
    private fun writableSecretPrefs(context: Context): SharedPreferences {
        val secure = SecurePrefs.get(context)
        if (secure == null) {
            throw SecureStorageUnavailableException()
        }
        return secure
    }

    @JvmStatic
    fun getOrCreateAddress(context: Context): String {
        synchronized(ADDRESS_CREATION_LOCK) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

            val savedAddress = prefs.getString(KEY_ADDRESS, null)
            if (savedAddress != null && savedAddress.isNotEmpty()) {
                // Best-effort: переносим legacy-секреты, но не мешаем чтению адреса.
                readSecret(context, KEY_PRIVATE_KEY)
                readSecret(context, KEY_MNEMONIC)
                return savedAddress
            }

            // Ключ мог сохраниться, а адрес — нет (падение между записями).
            // Восстанавливаем адрес из существующего секрета, а не создаём новый
            // кошелёк, иначе старый приватный ключ будет перезаписан.
            val existingKey = readSecret(context, KEY_PRIVATE_KEY)
            if (existingKey.isNotEmpty()) {
                val restored = getAddressFromPrivateKey(existingKey)
                if (restored.isNotEmpty()) {
                    prefs.edit().putString(KEY_ADDRESS, restored).commit()
                    return restored
                }
            }

            val secure = writableSecretPrefs(context)
            try {
                val mnemonic = createMnemonic()
                val normalizedKey = derivePrivateKeyFromMnemonic(mnemonic)
                val keyPair = ECKeyPair.create(BigInteger(normalizedKey, 16))
                val address = "0x" + Keys.getAddress(keyPair)
                val privateKeyHex = "0x$normalizedKey"

                // Сначала синхронно сохраняем секрет. Если запись не удалась,
                // адрес без ключа не записываем — иначе кошелёк станет «мёртвым».
                val stored: Boolean
                try {
                    stored = secure.edit()
                        .putString(KEY_PRIVATE_KEY, privateKeyHex)
                        .putString(KEY_MNEMONIC, mnemonic)
                        .commit()
                } catch (t: Throwable) {
                    throw SecureStorageUnavailableException()
                }
                if (!stored) {
                    throw SecureStorageUnavailableException()
                }
                prefs.edit()
                    .putString(KEY_ADDRESS, address)
                    .commit()

                return address
            } catch (e: SecureStorageUnavailableException) {
                throw e
            } catch (e: Exception) {
                throw RuntimeException(
                    context.getString(R.string.error_generate_validator_key), e
                )
            }
        }
    }

    /** Генерирует новую BIP-39 сид-фразу (128 бит энтропии, 12 слов). */
    @JvmStatic
    fun createMnemonic(): String {
        val entropy = ByteArray(16)
        SecureRandom().nextBytes(entropy)
        return MnemonicUtils.generateMnemonic(entropy)
    }

    @JvmStatic
    fun getMnemonic(context: Context?): String {
        if (context == null) {
            return ""
        }
        return readSecret(context, KEY_MNEMONIC).trim()
    }

    @JvmStatic
    fun getPrivateKeyHex(context: Context?): String {
        if (context == null) {
            return ""
        }
        val saved = readSecret(context, KEY_PRIVATE_KEY)
        if (saved.isNotEmpty()) {
            return saved
        }
        try {
            getOrCreateAddress(context)
        } catch (ignored: RuntimeException) {
            return ""
        }
        return readSecret(context, KEY_PRIVATE_KEY)
    }

    /**
     * Приводит введённый ключ к виду 64 hex-символа без префикса 0x.
     * Возвращает null, если строка пустая, содержит не hex-символы
     * или длиннее 64 символов. Короткие ключи дополняются ведущими нулями.
     */
    @JvmStatic
    fun normalizePrivateKey(input: String?): String? {
        if (input == null) {
            return null
        }
        var key = input.trim().replace("\\s+".toRegex(), "").lowercase(Locale.ROOT)
        if (key.startsWith("0x") || key.startsWith("0X")) {
            key = key.substring(2)
        }
        if (key.isEmpty() || key.length > 64 || !key.matches("[0-9a-f]+".toRegex())) {
            return null
        }
        val padded = StringBuilder()
        for (i in key.length until 64) {
            padded.append('0')
        }
        padded.append(key)
        return padded.toString()
    }

    /** Проверяет длину/формат ключа и что значение лежит в допустимом диапазоне secp256k1. */
    @JvmStatic
    fun isValidPrivateKey(input: String?): Boolean {
        val normalized = normalizePrivateKey(input) ?: return false
        try {
            val value = BigInteger(normalized, 16)
            if (value.signum() <= 0 || value.compareTo(SECP256K1_ORDER) >= 0) {
                return false
            }
            Keys.getAddress(ECKeyPair.create(value))
            return true
        } catch (t: Throwable) {
            return false
        }
    }

    /** Проверяет BIP-39 сид-фразу (12/15/18/21/24 слова, контрольная сумма). */
    @JvmStatic
    fun isValidMnemonic(input: String?): Boolean {
        val mnemonic = normalizeMnemonic(input) ?: return false
        try {
            return MnemonicUtils.validateMnemonic(mnemonic)
        } catch (t: Throwable) {
            return false
        }
    }

    private fun normalizeMnemonic(input: String?): String? {
        if (input == null) {
            return null
        }
        val mnemonic = input.trim().lowercase(Locale.ROOT)
            .replace("\\s+".toRegex(), " ")
        val words = mnemonic.split(" ")
        if (words.size != 12 && words.size != 15 && words.size != 18
            && words.size != 21 && words.size != 24
        ) {
            return null
        }
        return mnemonic
    }

    /** Выводит приватный ключ по пути m/44'/60'/0'/0/0 (Ethereum BIP-44). */
    @JvmStatic
    fun derivePrivateKeyFromMnemonic(input: String?): String {
        val mnemonic = normalizeMnemonic(input)
            ?: throw IllegalArgumentException("invalid_mnemonic")
        try {
            val seed = MnemonicUtils.generateSeed(mnemonic, "")
            val master = Bip32ECKeyPair.generateKeyPair(seed)
            val path = intArrayOf(
                44 or Bip32ECKeyPair.HARDENED_BIT,
                60 or Bip32ECKeyPair.HARDENED_BIT,
                0 or Bip32ECKeyPair.HARDENED_BIT,
                0,
                0
            )
            val child = Bip32ECKeyPair.deriveKeyPair(master, path)
            return normalizePrivateKey(child.privateKey.toString(16)) ?: ""
        } catch (t: Throwable) {
            throw IllegalArgumentException("invalid_mnemonic", t)
        }
    }

    /** Выводит 0x-адрес из приватного ключа (hex, с префиксом 0x или без). */
    @JvmStatic
    fun getAddressFromPrivateKey(privateKey: String?): String {
        val normalized = normalizePrivateKey(privateKey) ?: return ""
        try {
            val keyPair = ECKeyPair.create(BigInteger(normalized, 16))
            return "0x" + Keys.getAddress(keyPair)
        } catch (t: Throwable) {
            return ""
        }
    }

    /**
     * Восстанавливает аккаунт из приватного ключа или BIP-39 сид-фразы:
     * перезаписывает ключ и адрес в SharedPreferences. Возвращает адрес.
     *
     * @throws IllegalArgumentException если ключ/фраза не прошли проверку
     */
    @JvmStatic
    fun recoverAccount(context: Context, input: String?): String {
        synchronized(ADDRESS_CREATION_LOCK) {
            val mnemonic: String?
            val normalized: String?
            if (isValidMnemonic(input)) {
                mnemonic = normalizeMnemonic(input)
                normalized = derivePrivateKeyFromMnemonic(input)
            } else {
                mnemonic = null
                normalized = normalizePrivateKey(input)
            }

            if (normalized == null) {
                throw IllegalArgumentException("invalid_private_key")
            }
            val value = BigInteger(normalized, 16)
            if (value.signum() <= 0 || value.compareTo(SECP256K1_ORDER) >= 0) {
                throw IllegalArgumentException("invalid_private_key")
            }

            val address: String
            try {
                val keyPair = ECKeyPair.create(value)
                address = "0x" + Keys.getAddress(keyPair)
            } catch (t: Throwable) {
                throw IllegalArgumentException("invalid_private_key", t)
            }

            val secureEditor = writableSecretPrefs(context)
                .edit()
                .putString(KEY_PRIVATE_KEY, "0x$normalized")
            if (mnemonic == null) {
                secureEditor.remove(KEY_MNEMONIC)
            } else {
                secureEditor.putString(KEY_MNEMONIC, mnemonic)
            }
            val stored: Boolean
            try {
                stored = secureEditor.commit()
            } catch (t: Throwable) {
                throw SecureStorageUnavailableException()
            }
            if (!stored) {
                throw SecureStorageUnavailableException()
            }
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_ADDRESS, address)
                .apply()
            return address
        }
    }

    /** Считает балансы всех адресов по цепочке: награды + входящие - исходящие - комиссии. */
    @JvmStatic
    fun calculateBalancesFromChain(
        context: Context?, chain: List<String>?
    ): Map<String, Double> {
        val balances = HashMap<String, Double>()
        if (context == null || chain == null) {
            return balances
        }
        for (i in chain.indices) {
            try {
                val block = JSONObject(chain[i])
                val validator = TransferManager.normalizeAddress(
                    block.optString("validator", "")
                )
                if (validator.isNotEmpty()) {
                    val reward = Tokenomics.getBlockReward(
                        context, block.optInt("index", i)
                    )
                    if (reward > 0.0) {
                        balances[validator] =
                            (balances[validator] ?: 0.0) + reward
                    }
                }
                for (tx in TransferManager.extractTransactions(
                    block.optString("data", "")
                )) {
                    applyTransactionDelta(balances, tx)
                }
            } catch (ignored: Throwable) {
                Log.e("KeyManager", "Ignored exception in KeyManager", ignored)
            }
        }
        return balances
    }

    @JvmStatic
    fun calculateBalanceFromChain(
        context: Context?, chain: List<String>?, address: String?
    ): Double {
        val target = TransferManager.normalizeAddress(address)
        if (target.isEmpty()) {
            return 0.0
        }
        return calculateBalancesFromChain(context, chain)[target] ?: 0.0
    }

    /** Пересчитывает и сохраняет локальный баланс из цепочки блоков. */
    @JvmStatic
    fun recalculateBalanceFromChain(
        context: Context?, chain: List<String>?, myAddress: String?
    ): Double {
        val balance = calculateBalanceFromChain(context, chain, myAddress)
        setLocalBalance(context, balance)
        return balance
    }

    @JvmStatic
    fun recalculateBalanceFromChain(
        context: Context?, storage: BlockStorage?, myAddress: String?
    ): Double {
        val chain = if (storage == null) {
            Collections.emptyList()
        } else {
            storage.allBlocks
        }
        return recalculateBalanceFromChain(context, chain, myAddress)
    }

    /**
     * Немедленно пересчитывает баланс из локальной цепочки и уведомляет UI.
     * В SPV-режиме полной цепочки нет, поэтому оставляем текущий баланс.
     */
    @JvmStatic
    fun refreshLocalBalance(context: Context?): Double {
        if (context == null) {
            return 0.0
        }
        val balance = try {
            val storage = BlockStorage(context)
            if (storage.isSpvMode()) {
                getLocalBalance(context)
            } else {
                recalculateBalanceFromChain(
                    context, storage, getOrCreateAddress(context)
                )
            }
        } catch (t: Throwable) {
            getLocalBalance(context)
        }
        try {
            LocalBroadcastManager.getInstance(context.applicationContext)
                .sendBroadcast(Intent(TransferManager.ACTION_BALANCE_CHANGED))
        } catch (ignored: Throwable) {
            Log.e("KeyManager", "Ignored exception in KeyManager", ignored)
        }
        return balance
    }

    /**
     * Инкрементально применяет один блок к локальному балансу.
     * Используется в SPV-режиме, где полная цепочка не хранится.
     */
    @JvmStatic
    fun applyBlockToLocalBalance(
        context: Context?, blockJson: String?, myAddress: String?
    ): Double {
        if (context == null || blockJson == null || blockJson.trim().isEmpty()) {
            return getLocalBalance(context)
        }
        val local = TransferManager.normalizeAddress(myAddress)
        if (local.isEmpty()) {
            return getLocalBalance(context)
        }
        try {
            val block = JSONObject(blockJson)
            val index = block.optInt("index", -1)
            val validator = TransferManager.normalizeAddress(
                block.optString("validator", "")
            )
            var delta = 0.0
            if (local == validator) {
                delta += Tokenomics.getBlockReward(context, index)
            }
            for (tx in TransferManager.extractTransactions(
                block.optString("data", "")
            )) {
                try {
                    val from = TransferManager.normalizeAddress(tx.optString("from", ""))
                    val to = TransferManager.normalizeAddress(tx.optString("to", ""))
                    val amount = BigDecimal(tx.optString("amount", "0"))
                    val fee = BigDecimal(tx.optString("fee", "0"))
                    val value = amount.toDouble()
                    if (value <= 0.0) {
                        continue
                    }
                    if (local == from) {
                        delta -= value + fee.toDouble()
                    }
                    if (local == to) {
                        delta += value
                    }
                } catch (ignored: Throwable) {
                    Log.e("KeyManager", "Ignored exception in KeyManager", ignored)
                }
            }
            return applyLocalBalanceDelta(context, delta)
        } catch (t: Throwable) {
            return getLocalBalance(context)
        }
    }

    private fun applyTransactionDelta(balances: MutableMap<String, Double>, tx: JSONObject) {
        try {
            val from = TransferManager.normalizeAddress(tx.optString("from", ""))
            val to = TransferManager.normalizeAddress(tx.optString("to", ""))
            val amount = BigDecimal(tx.optString("amount", "0"))
            val fee = BigDecimal(tx.optString("fee", "0"))
            val value = amount.toDouble()
            val commission = fee.toDouble()
            if (value <= 0.0) {
                return
            }
            if (from.isNotEmpty()) {
                balances[from] = (balances[from] ?: 0.0) - value - commission
            }
            if (to.isNotEmpty()) {
                balances[to] = (balances[to] ?: 0.0) + value
            }
        } catch (ignored: Throwable) {
            Log.e("KeyManager", "Ignored exception in KeyManager", ignored)
        }
    }

    @JvmStatic
    fun setLocalBalance(context: Context?, balance: Double) {
        if (context == null) {
            return
        }
        synchronized(BALANCE_LOCK) {
            var safeBalance = balance
            if (safeBalance.isNaN() || safeBalance.isInfinite() || safeBalance < 0) {
                safeBalance = 0.0
            }
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(
                    KEY_LOCAL_BALANCE,
                    BigDecimal.valueOf(safeBalance).toPlainString()
                )
                .apply()
        }
    }

    @JvmStatic
    fun getLocalBalance(context: Context?): Double {
        if (context == null) {
            return 0.0
        }
        synchronized(BALANCE_LOCK) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val value = prefs.all[KEY_LOCAL_BALANCE]
            if (value is Number) {
                return value.toDouble()
            }
            if (value is String) {
                try {
                    return value.toDouble()
                } catch (ignored: NumberFormatException) {
                    Log.e("KeyManager", "Ignored exception in KeyManager", ignored)
                }
            }
            return 0.0
        }
    }

    @JvmStatic
    fun addLocalBalance(context: Context?, amount: Double) {
        applyLocalBalanceDelta(context, amount)
    }

    /**
     * Атомарно применяет изменение баланса под [BALANCE_LOCK].
     * Read-modify-write не может потерять параллельное обновление.
     */
    @JvmStatic
    fun applyLocalBalanceDelta(context: Context?, delta: Double): Double {
        if (context == null) {
            return 0.0
        }
        synchronized(BALANCE_LOCK) {
            val balance = Math.max(0.0, getLocalBalance(context) + delta)
            setLocalBalance(context, balance)
            return balance
        }
    }

    @JvmStatic
    fun getOrCreateKeyPair(context: Context?): ECKeyPair? {
        val hex = getPrivateKeyHex(context)
        if (hex.isEmpty()) {
            return null
        }
        val clean = if (hex.startsWith("0x") || hex.startsWith("0X")) {
            hex.substring(2)
        } else {
            hex
        }
        try {
            return ECKeyPair.create(BigInteger(clean, 16))
        } catch (t: Throwable) {
            return null
        }
    }

    @JvmStatic
    fun getTotalBlocksSigned(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_TOTAL_BLOCKS_SIGNED, 0)
    }

    @JvmStatic
    fun incrementTotalBlocksSigned(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putInt(KEY_TOTAL_BLOCKS_SIGNED, getTotalBlocksSigned(context) + 1)
            .apply()
    }

    /**
     * Уникальный идентификатор устройства/установки, привязанный к ключу в Android Keystore.
     * Ключ EC P-256 нельзя экспортировать; при сбросе телефона ключ пропадёт.
     */
    @JvmStatic
    fun getOrCreateDeviceId(context: Context): String {
        return DeviceIdentity.getOrCreateDeviceId(context)
    }
}
