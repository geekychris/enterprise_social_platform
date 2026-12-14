package com.social.app.service;

/** The person authenticated at the provider but may not use this app (no grant, or unsafe account match). */
public class OidcAccessDeniedException extends RuntimeException {
    public OidcAccessDeniedException(String message) {
        super(message);
    }
}
