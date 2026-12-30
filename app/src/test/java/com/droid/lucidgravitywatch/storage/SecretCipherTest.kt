package com.droid.lucidgravitywatch.storage

import android.security.keystore.KeyPermanentlyInvalidatedException
import java.io.IOException
import java.security.InvalidKeyException
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import javax.crypto.BadPaddingException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretCipherTest {

    @Test
    fun onlyAnInvalidatedKeyOrAForeignValue_meansTheStoredSignInIsGone() {
        assertTrue(isGoneForGood(KeyPermanentlyInvalidatedException()))
        assertTrue(isGoneForGood(AEADBadTagException()))
        assertTrue(isGoneForGood(BadPaddingException()))

        // What the Keystore throws when it is busy or its hardware does not answer: the stored
        // value may be fine, so it must not be deleted.
        assertFalse(isGoneForGood(InvalidKeyException("Keystore operation failed")))
        assertFalse(isGoneForGood(UnrecoverableKeyException("Failed to obtain information about key")))
        assertFalse(isGoneForGood(IllegalStateException("No key reported")))
        assertFalse(isGoneForGood(IOException()))
    }
}
