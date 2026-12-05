package com.connecta.backend.auth.dto;

import jakarta.servlet.http.HttpServletRequest;

public record ClientInfo(String userAgent, String ip) {
    public static final ClientInfo UNKNOWN = new ClientInfo(null, null);

    static final int MAX_USER_AGENT = 255;

    public static ClientInfo from(HttpServletRequest request) {
        String agent = request.getHeader("User-Agent");
        if (agent != null && agent.length() > MAX_USER_AGENT) {
            agent = agent.substring(0, MAX_USER_AGENT);
        }
        return new ClientInfo(agent, request.getRemoteAddr());
    }
}
