package com.mediastudio.agent;

/** Test-only access to package-private prompt helpers. */
public final class AgentPromptsAccess {
    public static String rule(String host, boolean english) {
        return AgentPrompts.hostRule(host, english);
    }
}
