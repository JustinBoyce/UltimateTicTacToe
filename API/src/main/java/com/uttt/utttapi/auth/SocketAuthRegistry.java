package com.uttt.utttapi.auth;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

import com.corundumstudio.socketio.SocketIOClient;

@Component
public class SocketAuthRegistry {

    private final Map<UUID, AuthenticatedSocketUser> sessionToUser = new ConcurrentHashMap<>();
    private final Map<UUID, Set<SocketIOClient>> userToSockets = new ConcurrentHashMap<>();

    public void bind(SocketIOClient client, AuthenticatedSocketUser user) {
        if (client == null || user == null) {
            return;
        }
        UUID socketId = client.getSessionId();
        AuthenticatedSocketUser previous = sessionToUser.put(socketId, user);
        if (previous != null && !previous.userId().equals(user.userId())) {
            removeFromUserIndex(previous.userId(), client);
        }
        userToSockets.computeIfAbsent(user.userId(), id -> ConcurrentHashMap.newKeySet()).add(client);
    }

    public AuthenticatedSocketUser unbind(SocketIOClient client) {
        if (client == null) {
            return null;
        }
        AuthenticatedSocketUser removed = sessionToUser.remove(client.getSessionId());
        if (removed != null) {
            removeFromUserIndex(removed.userId(), client);
        }
        return removed;
    }

    public Optional<AuthenticatedSocketUser> getUser(SocketIOClient client) {
        if (client == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(sessionToUser.get(client.getSessionId()));
    }

    public Optional<UUID> getUserId(SocketIOClient client) {
        return getUser(client).map(AuthenticatedSocketUser::userId);
    }

    public List<SocketIOClient> updateDisplayNameForUser(UUID userId, String newDisplayName) {
        if (userId == null) {
            return List.of();
        }
        Set<SocketIOClient> sockets = userToSockets.get(userId);
        if (sockets == null || sockets.isEmpty()) {
            return List.of();
        }
        List<SocketIOClient> updatedClients = new ArrayList<>();
        for (SocketIOClient client : sockets) {
            sessionToUser.computeIfPresent(client.getSessionId(), (sid, current) ->
                    current.userId().equals(userId) ? current.withDisplayName(newDisplayName) : current);
            if (client.isChannelOpen()) {
                updatedClients.add(client);
            }
        }
        return updatedClients;
    }

    private void removeFromUserIndex(UUID userId, SocketIOClient client) {
        userToSockets.computeIfPresent(userId, (id, set) -> {
            set.remove(client);
            return set.isEmpty() ? null : set;
        });
    }
}
