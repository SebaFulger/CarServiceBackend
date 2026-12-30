package com.carservice.push;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;

/** Reads the private keys that Apple and Google hand out as text. */
final class SigningKeys {

    private SigningKeys() {}

    /**
     * With or without the lines around it. In a variable, the line breaks may have become {@code \n}, or nothing.
     *
     * @throws IllegalStateException without the key, which nobody may find in a log
     */
    static PrivateKey read(String algorithm, String pem) {
        String base64 = pem.replaceAll("-----(BEGIN|END) PRIVATE KEY-----", "")
                .replace("\\n", "")
                .replaceAll("\\s", "");
        try {
            return KeyFactory.getInstance(algorithm)
                    .generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(base64)));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("A key for messages to phones cannot be read, see README.md");
        }
    }
}
