package com.buffy.storagevault;

/** An error with a short code that the vault server shows to Buffy. */
public class VaultException extends RuntimeException {
    public final String code;

    public VaultException(String code, String message) {
        super(message);
        this.code = code == null ? "ERROR" : code;
    }
}
