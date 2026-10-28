package ai.msg.deploymentorchestrator.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;


class TokenCipherTest {

    private final TokenCipher cipher = new TokenCipher("a-key-that-is-long-enough-for-tests");

    @Test
    void roundTrips() {
        String token = "11a2b3c4d5e6f7a8b9c0d1e2f3a4b5c6d7";
        assertEquals(token, cipher.decrypt(cipher.encrypt(token)));
    }

    @Test
    void neverStoresTheSameCiphertextTwice() {
        // A fresh IV each time, so two users with the same token are not visibly the same.
        assertNotEquals(cipher.encrypt("same"), cipher.encrypt("same"));
    }

    @Test
    void refusesAValueEncryptedUnderAnotherKey() {
        // What a rotated key looks like: it has to fail, so the user is asked again, rather than
        // decrypt to garbage that is then sent to Jenkins as a token.
        String sealed = new TokenCipher("the-old-key-before-rotation-xxxxx").encrypt("token");
        assertThrows(IllegalStateException.class, () -> cipher.decrypt(sealed));
    }

    @Test
    void refusesToWorkWithoutAKey() {
        assertThrows(IllegalStateException.class, () -> new TokenCipher(""));
    }
}
