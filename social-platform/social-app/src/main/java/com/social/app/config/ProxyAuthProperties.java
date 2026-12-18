package com.social.app.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Trust in the cloud-stack proxy's identity headers (SOCENT-4). Off by default. When on, a request
 * carrying any {@code X-Cloudstack-*} header must also carry the proxy's shared secret; otherwise 401.
 * Header names are configuration because the proxy contract is owned by cloud-stack.
 */
@Component
@ConfigurationProperties(prefix = "social.proxy-auth")
public class ProxyAuthProperties {

    private boolean enabled = false;
    /** Shared with the proxy; required when enabled. Never logged. */
    private String secret = "";
    private String headerPrefix = "X-Cloudstack-";
    private String secretHeader = "X-Cloudstack-Proxy-Secret";
    private String subjectHeader = "X-Cloudstack-Subject";
    private String emailHeader = "X-Cloudstack-Email";
    private String nameHeader = "X-Cloudstack-Name";
    private String rolesHeader = "X-Cloudstack-Roles";

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getSecret() { return secret; }
    public void setSecret(String secret) { this.secret = secret; }
    public String getHeaderPrefix() { return headerPrefix; }
    public void setHeaderPrefix(String headerPrefix) { this.headerPrefix = headerPrefix; }
    public String getSecretHeader() { return secretHeader; }
    public void setSecretHeader(String secretHeader) { this.secretHeader = secretHeader; }
    public String getSubjectHeader() { return subjectHeader; }
    public void setSubjectHeader(String subjectHeader) { this.subjectHeader = subjectHeader; }
    public String getEmailHeader() { return emailHeader; }
    public void setEmailHeader(String emailHeader) { this.emailHeader = emailHeader; }
    public String getNameHeader() { return nameHeader; }
    public void setNameHeader(String nameHeader) { this.nameHeader = nameHeader; }
    public String getRolesHeader() { return rolesHeader; }
    public void setRolesHeader(String rolesHeader) { this.rolesHeader = rolesHeader; }
}
