package com.eranitor.tcc.infra.observability;

import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Decorator que mede BCrypt sem alterar o custo (strength 10 permanece intacto).
 * As credenciais nunca entram no log: apenas a operação e a duração.
 */
public class TimedPasswordEncoder implements PasswordEncoder {

    private final PasswordEncoder delegate;

    public TimedPasswordEncoder(PasswordEncoder delegate) {
        this.delegate = delegate;
    }

    @Override
    public String encode(CharSequence rawPassword) {
        return AuthMetrics.timed("password.encode", () -> delegate.encode(rawPassword));
    }

    @Override
    public boolean matches(CharSequence rawPassword, String encodedPassword) {
        return AuthMetrics.timed("password.matches", () -> delegate.matches(rawPassword, encodedPassword));
    }

    @Override
    public boolean upgradeEncoding(String encodedPassword) {
        return delegate.upgradeEncoding(encodedPassword);
    }
}
