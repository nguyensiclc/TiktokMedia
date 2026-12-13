package com.mediastudio.agent;

/** Test access to package-private helpers of AgentService. */
public final class AgentServiceAccess {
    private AgentServiceAccess() {}

    public static String emphasis(com.fasterxml.jackson.databind.JsonNode n) {
        return AgentService.emphasis(n);
    }
}
