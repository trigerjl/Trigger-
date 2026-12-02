package com.triger.poc;

import org.junit.Before;
import org.junit.Test;
import org.web3j.crypto.ECKeyPair;
import org.web3j.crypto.Keys;
import org.web3j.crypto.Sign;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class KeyManagerTest {

    @Before
    public void setUp() {
        CryptoUtils.setupBouncyCastle();
    }

    @Test
    public void generatedWalletHasAddressAndMnemonic() {
        String mnemonic = KeyManager.createMnemonic();

        assertNotNull(mnemonic);
        assertFalse(mnemonic.trim().isEmpty());
        assertTrue(KeyManager.isValidMnemonic(mnemonic));

        String privateKey = KeyManager.derivePrivateKeyFromMnemonic(mnemonic);
        assertTrue(KeyManager.isValidPrivateKey(privateKey));

        String address = KeyManager.getAddressFromPrivateKey(privateKey);
        assertTrue(TransferManager.isValidAddress(address));
        assertEquals(42, address.length());
    }

    @Test
    public void mnemonicRecoveryProducesSameAddress() {
        String mnemonic = KeyManager.createMnemonic();
        String firstPrivateKey = KeyManager.derivePrivateKeyFromMnemonic(mnemonic);
        String firstAddress = KeyManager.getAddressFromPrivateKey(firstPrivateKey);

        // Имитируем восстановление в новом кошельке: сохраняется только сид-фраза.
        String savedPhrase = mnemonic;
        String restoredPrivateKey = KeyManager.derivePrivateKeyFromMnemonic(savedPhrase);
        String restoredAddress = KeyManager.getAddressFromPrivateKey(restoredPrivateKey);

        assertTrue(KeyManager.isValidPrivateKey(restoredPrivateKey));
        assertEquals(firstPrivateKey, restoredPrivateKey);
        assertEquals(firstAddress, restoredAddress);
    }

    @Test
    public void signedMessageRecoversToWalletAddress() throws Exception {
        String mnemonic = KeyManager.createMnemonic();
        String privateKey = KeyManager.derivePrivateKeyFromMnemonic(mnemonic);
        ECKeyPair keyPair = ECKeyPair.create(new BigInteger(privateKey, 16));
        String expectedAddress = "0x" + Keys.getAddress(keyPair);

        byte[] message = "Trigger test message".getBytes(StandardCharsets.UTF_8);
        Sign.SignatureData signature = Sign.signPrefixedMessage(message, keyPair);
        BigInteger recoveredPublicKey = Sign.signedPrefixedMessageToKey(message, signature);
        String recoveredAddress = "0x" + Keys.getAddress(recoveredPublicKey);

        assertEquals(expectedAddress, recoveredAddress);
    }
}
