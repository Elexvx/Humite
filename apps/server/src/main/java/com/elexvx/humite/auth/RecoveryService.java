package com.elexvx.humite.auth;

import com.elexvx.humite.audit.AuditService;
import com.elexvx.humite.common.ApiException;
import com.elexvx.humite.common.Digests;
import com.elexvx.humite.common.HumiteLocaleFilter;
import com.elexvx.humite.common.HumiteMessages;
import com.elexvx.humite.common.RequestLocaleResolver;
import com.elexvx.humite.users.HumiteUser;
import com.elexvx.humite.users.SiteSettingsService;
import com.elexvx.humite.users.UserRepository;
import com.elexvx.humite.users.UserStatus;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;
import org.jooq.DSLContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.context.i18n.LocaleContext;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Service
@Profile("api")
public class RecoveryService {
    private static final Logger log = LoggerFactory.getLogger(RecoveryService.class);

    private final DSLContext db;
    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final MailService mail;
    private final AuditService audit;
    private final PasswordPolicyService passwordPolicy;
    private final HumiteMessages messages;
    private final SiteSettingsService siteSettings;
    private final TwoFactorService twoFactor;
    private final TwoFactorCrypto twoFactorCrypto;
    private final TransactionTemplate shortTx;
    private final Executor mailExecutor;

    public RecoveryService(
            DSLContext db,
            UserRepository users,
            PasswordEncoder passwords,
            MailService mail,
            AuditService audit,
            PasswordPolicyService passwordPolicy) {
        this(db, users, passwords, mail, audit, passwordPolicy, (HumiteMessages) null, null, null, null, null, null);
    }

    @Autowired
    public RecoveryService(
            DSLContext db,
            UserRepository users,
            PasswordEncoder passwords,
            MailService mail,
            AuditService audit,
            PasswordPolicyService passwordPolicy,
            ObjectProvider<HumiteMessages> messagesProvider,
            ObjectProvider<SiteSettingsService> siteSettingsProvider,
            ObjectProvider<TwoFactorService> twoFactorProvider,
            ObjectProvider<TwoFactorCrypto> twoFactorCryptoProvider,
            ObjectProvider<PlatformTransactionManager> transactionManagerProvider,
            @Qualifier("recoveryMailExecutor") ObjectProvider<Executor> mailExecutorProvider) {
        this(
                db,
                users,
                passwords,
                mail,
                audit,
                passwordPolicy,
                messagesProvider == null ? null : messagesProvider.getIfAvailable(),
                siteSettingsProvider == null ? null : siteSettingsProvider.getIfAvailable(),
                twoFactorProvider == null ? null : twoFactorProvider.getIfAvailable(),
                twoFactorCryptoProvider == null ? null : twoFactorCryptoProvider.getIfAvailable(),
                transactionManagerProvider == null ? null : transactionManagerProvider.getIfAvailable(),
                mailExecutorProvider == null ? null : mailExecutorProvider.getIfAvailable());
    }

    RecoveryService(
            DSLContext db,
            UserRepository users,
            PasswordEncoder passwords,
            MailService mail,
            AuditService audit,
            PasswordPolicyService passwordPolicy,
            HumiteMessages messages,
            SiteSettingsService siteSettings) {
        this(db, users, passwords, mail, audit, passwordPolicy, messages, siteSettings, null, null, null, null);
    }

    RecoveryService(
            DSLContext db,
            UserRepository users,
            PasswordEncoder passwords,
            MailService mail,
            AuditService audit,
            PasswordPolicyService passwordPolicy,
            HumiteMessages messages,
            SiteSettingsService siteSettings,
            TwoFactorService twoFactor,
            TwoFactorCrypto twoFactorCrypto) {
        this(db, users, passwords, mail, audit, passwordPolicy, messages, siteSettings, twoFactor, twoFactorCrypto, null, null);
    }

    RecoveryService(
            DSLContext db,
            UserRepository users,
            PasswordEncoder passwords,
            MailService mail,
            AuditService audit,
            PasswordPolicyService passwordPolicy,
            HumiteMessages messages,
            SiteSettingsService siteSettings,
            TwoFactorService twoFactor,
            TwoFactorCrypto twoFactorCrypto,
            PlatformTransactionManager transactionManager,
            Executor mailExecutor) {
        this.db = db;
        this.users = users;
        this.passwords = passwords;
        this.mail = mail;
        this.audit = audit;
        this.passwordPolicy = passwordPolicy;
        this.messages = messages != null ? messages : HumiteMessages.defaultInstance();
        this.siteSettings = siteSettings;
        this.twoFactor = twoFactor;
        this.twoFactorCrypto = twoFactorCrypto;
        if (transactionManager != null) {
            var template = new TransactionTemplate(transactionManager);
            template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            this.shortTx = template;
        } else {
            this.shortTx = null;
        }
        this.mailExecutor = mailExecutor != null ? mailExecutor : Runnable::run;
    }

    public record RecoveryOptions(boolean mailEnabled, boolean twoFactorConfigured) {}

    public RecoveryOptions options() {
        return new RecoveryOptions(
                mail.settings().enabled(),
                twoFactorCrypto != null && twoFactorCrypto.configured());
    }

    @Transactional(noRollbackFor = ApiException.class, rollbackFor = Exception.class)
    public void resetWithTwoFactor(String username, String code, boolean recovery, String newPassword) {
        if (twoFactorCrypto == null || !twoFactorCrypto.configured() || twoFactor == null) {
            throw ApiException.localizedConflict("TWO_FACTOR_UNCONFIGURED", "error.two_factor.unconfigured");
        }
        String normalized = username == null ? "" : username.trim();
        var user = normalized.isBlank()
                ? null
                : users.findByUsername(normalized).filter(u -> u.status() == UserStatus.ACTIVE).orElse(null);
        if (user == null) {
            throw ApiException.localizedBadRequest("TWO_FACTOR_INVALID", "error.recovery.two_factor_invalid");
        }
        if (mail.settings().enabled() && !email(user.id()).isBlank()) {
            throw ApiException.localizedBadRequest("TWO_FACTOR_INVALID", "error.recovery.two_factor_invalid");
        }
        twoFactor.verifyForPasswordReset(user.id(), code, recovery, () -> passwordPolicy.validate(newPassword));
        users.updatePassword(user.id(), passwords.encode(newPassword));
        users.revokeSessions(user.id());
        db.execute("delete from recovery_tokens where user_id=?", user.id());
        audit.record(user.id(), "PASSWORD_RESET", "USER", user.id().toString(), null, null, null, null, "SUCCEEDED", "{}");
    }

    public String email(UUID id) {
        return db.fetchOptional("select email from recovery_mailboxes where user_id=?", id)
                .map(r -> r.get(0, String.class))
                .orElse("");
    }

    // 绑定验证邮件在短事务提交并释放数据库连接后发送，避免 SMTP 阻塞占满连接池。
    // Verification mail is sent only after the short token-issuance transaction commits and releases the JDBC connection.
    public void bind(HumiteUser user, String passwordMatchedEmail, String password) {
        if (!passwords.matches(password, user.passwordHash())) {
            throw ApiException.localizedBadRequest("CURRENT_PASSWORD_INVALID", "error.auth.current_password_invalid");
        }
        String normalizedEmail = passwordMatchedEmail.toLowerCase(Locale.ROOT).trim();
        MailService.Settings mailSettings = mail.settings();
        if (!mailSettings.enabled()) {
            throw ApiException.localizedBadRequest("MAIL_DISABLED", "error.mail.disabled");
        }
        Locale targetLocale = resolveEmailLocale(user);
        IssuedToken issued = persistTokenInShortTransaction(user, normalizedEmail, "BIND", mailSettings.publicUrl(), targetLocale);
        deliverOrCleanupSynchronously(issued);
    }

    // 找回密码请求在短事务提交后通过有界异步执行器投递邮件，消除连接占用与账户枚举时序差。
    // Password reset mail is dispatched asynchronously post-commit to eliminate JDBC pool starvation and account-enumeration timing differences.
    public void request(String email) {
        MailService.Settings mailSettings = mail.settings();
        if (!mailSettings.enabled()) {
            throw ApiException.localizedBadRequest("MAIL_DISABLED", "error.mail.disabled");
        }
        String normalizedEmail = email.toLowerCase(Locale.ROOT).trim();
        var id = db.fetchOptional("select user_id from recovery_mailboxes where email=?", normalizedEmail)
                .map(r -> r.get(0, UUID.class));
        id.flatMap(users::findById)
                .filter(u -> u.status() == UserStatus.ACTIVE)
                .ifPresent(user -> {
                    Locale targetLocale = resolveEmailLocale(user);
                    IssuedToken issued = persistTokenInShortTransaction(
                            user, normalizedEmail, "RESET", mailSettings.publicUrl(), targetLocale);
                    dispatchResetMailAsync(user.id(), issued);
                });
    }

    private IssuedToken persistTokenInShortTransaction(
            HumiteUser user,
            String email,
            String purpose,
            String publicUrl,
            Locale targetLocale) {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        String tokenHash = hash(token);
        String subjectKey = "BIND".equals(purpose) ? "mail.recovery.bind.subject" : "mail.recovery.reset.subject";
        String bodyKey = "BIND".equals(purpose) ? "mail.recovery.bind.body" : "mail.recovery.reset.body";
        String link = publicUrl + "/recover#" + purpose.toLowerCase(Locale.ROOT) + "=" + token;
        String subject = messages.get(targetLocale, subjectKey);
        String body = messages.get(targetLocale, bodyKey, link);

        runInShortTransaction(() -> {
            // 按用户串行化令牌签发写入，毫秒级提交后立即释放锁与数据库连接。
            // Serialize token writes per user in a millisecond transaction before performing network SMTP I/O.
            db.execute("select pg_advisory_xact_lock(hashtext(?))", "recovery:" + user.id());
            db.execute("delete from recovery_tokens where expires_at<now() or (user_id=? and purpose=?)", user.id(), purpose);
            db.execute(
                    "insert into recovery_tokens values(?,?,?,?,?,now()+interval '30 minutes')",
                    tokenHash,
                    user.id(),
                    purpose,
                    email,
                    user.passwordHash());
            return null;
        });
        return new IssuedToken(tokenHash, email, subject, body);
    }

    private void deliverOrCleanupSynchronously(IssuedToken issued) {
        try {
            mail.send(issued.email(), issued.subject(), issued.body());
        } catch (RuntimeException exception) {
            cleanupFailedToken(issued.tokenHash());
            throw exception;
        }
    }

    private void dispatchResetMailAsync(UUID userId, IssuedToken issued) {
        try {
            mailExecutor.execute(() -> {
                try {
                    mail.send(issued.email(), issued.subject(), issued.body());
                } catch (RuntimeException exception) {
                    cleanupFailedToken(issued.tokenHash());
                    audit.record(
                            userId,
                            "PASSWORD_RESET_MAIL_FAILED",
                            "USER",
                            userId.toString(),
                            null,
                            null,
                            null,
                            null,
                            "FAILED",
                            "{}");
                }
            });
        } catch (RejectedExecutionException rejected) {
            log.warn("Rejected password reset mail task for user={}: {}", userId, rejected.getMessage());
            cleanupFailedToken(issued.tokenHash());
            audit.record(
                    userId,
                    "PASSWORD_RESET_MAIL_FAILED",
                    "USER",
                    userId.toString(),
                    null,
                    null,
                    null,
                    null,
                    "FAILED",
                    "{}");
        }
    }

    private void cleanupFailedToken(String tokenHash) {
        try {
            runInShortTransaction(() -> {
                db.execute("delete from recovery_tokens where token_hash=?", tokenHash);
                return null;
            });
        } catch (RuntimeException cleanupError) {
            log.warn("Failed to remove undelivered recovery token: {}", cleanupError.getMessage());
        }
    }

    private <T> T runInShortTransaction(Supplier<T> work) {
        if (shortTx != null) {
            return shortTx.execute(status -> work.get());
        }
        return work.get();
    }

    // 消费令牌与更新身份处于同一事务；密码或绑定邮箱变化会使旧重置链接失效。
    // Token consumption and identity updates share a transaction; changed passwords or bound email invalidate old reset links.
    @Transactional(rollbackFor = Exception.class)
    public void consume(String token, String purpose, String newPassword) {
        String digest = hash(token);
        var candidate = db.fetchOptional("select user_id from recovery_tokens where token_hash=?", digest)
                .orElseThrow(RecoveryService::invalid);
        UUID id = candidate.get(0, UUID.class);
        db.execute("select pg_advisory_xact_lock(hashtext(?))", "recovery:" + id);
        var row = db.fetchOptional(
                        "delete from recovery_tokens where token_hash=? and purpose=? and expires_at>now() returning *",
                        digest,
                        purpose)
                .orElseThrow(RecoveryService::invalid);
        var user = users.findById(id).filter(u -> u.status() == UserStatus.ACTIVE).orElseThrow(RecoveryService::invalid);
        if (!user.passwordHash().equals(row.get("password_hash", String.class))) {
            throw invalid();
        }
        String email = row.get("email", String.class);
        if ("BIND".equals(purpose)) {
            if (db.fetchOptional("select 1 from recovery_mailboxes where email=? and user_id<>?", email, id).isPresent()) {
                throw ApiException.localizedBadRequest("EMAIL_UNAVAILABLE", "error.recovery.email_unavailable");
            }
            db.execute(
                    "insert into recovery_mailboxes values(?,?) on conflict(user_id) do update set email=excluded.email",
                    id,
                    email);
        } else {
            if (!email.equals(email(id))) {
                throw invalid();
            }
            passwordPolicy.validate(newPassword);
            users.updatePassword(id, passwords.encode(newPassword));
            users.revokeSessions(id);
        }
        db.execute("delete from recovery_tokens where user_id=?", id);
        audit.record(
                id,
                "BIND".equals(purpose) ? "RECOVERY_EMAIL_VERIFIED" : "PASSWORD_RESET",
                "USER",
                id.toString(),
                null,
                null,
                null,
                null,
                "SUCCEEDED",
                "{}");
    }

    Locale resolveEmailLocale(HumiteUser user) {
        Locale preferred = RequestLocaleResolver.normalizeCanonicalTag(user != null ? user.preferredLanguage() : null);
        if (preferred != null) {
            return preferred;
        }
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            var request = attrs.getRequest();
            if (request != null) {
                Locale fromHeaders = RequestLocaleResolver.resolveFromHeaders(request);
                if (fromHeaders != null) {
                    return fromHeaders;
                }
            }
        } else {
            Locale filterLocale = HumiteLocaleFilter.activeLocale();
            if (filterLocale != null) {
                return RequestLocaleResolver.EN.getLanguage().equalsIgnoreCase(filterLocale.getLanguage())
                        ? RequestLocaleResolver.EN
                        : RequestLocaleResolver.ZH_CN;
            }
            LocaleContext context = LocaleContextHolder.getLocaleContext();
            if (context != null && context.getLocale() != null) {
                String lang = context.getLocale().getLanguage();
                if ("zh".equalsIgnoreCase(lang)) {
                    return RequestLocaleResolver.ZH_CN;
                }
                if ("en".equalsIgnoreCase(lang)) {
                    return RequestLocaleResolver.EN;
                }
            }
        }
        if (siteSettings != null) {
            try {
                SiteSettingsService.Settings current = siteSettings.current();
                if (current != null) {
                    Locale siteDefault = RequestLocaleResolver.normalizeCanonicalTag(current.defaultLanguage());
                    if (siteDefault != null) {
                        return siteDefault;
                    }
                }
            } catch (RuntimeException ignored) {
                // Fail open if site settings cannot be read.
            }
        }
        return RequestLocaleResolver.ZH_CN;
    }

    static String hash(String token) {
        if (token == null || !token.matches("[A-Za-z0-9_-]{43}")) {
            throw invalid();
        }
        return Digests.sha256Hex(token);
    }

    private static ApiException invalid() {
        return ApiException.localizedBadRequest("RECOVERY_LINK_INVALID", "error.recovery.link_invalid");
    }

    private record IssuedToken(String tokenHash, String email, String subject, String body) {}
}
