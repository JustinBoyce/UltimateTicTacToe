package com.uttt.utttapi.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.corundumstudio.socketio.BroadcastOperations;
import com.corundumstudio.socketio.SocketIOClient;
import com.corundumstudio.socketio.SocketIOServer;
import com.uttt.utttapi.messages.Message;
import com.uttt.utttapi.room.Room;

class SocketServiceSecurityTest {

    private RoomService roomService;
    private SocketIOServer server;
    private SocketService socketService;

    @BeforeEach
    void setUp() {
        roomService = mock(RoomService.class);
        server = mock(SocketIOServer.class);
        socketService = new SocketService(roomService, server);
    }

    private SocketIOClient mockClient() {
        SocketIOClient client = mock(SocketIOClient.class);
        when(client.getSessionId()).thenReturn(UUID.randomUUID());
        return client;
    }

    @Test
    void sendMessageRejectsNonMemberOfRoom() {
        SocketIOClient playerX = mockClient();
        SocketIOClient playerO = mockClient();
        SocketIOClient outsider = mockClient();

        Room room = new Room("ABC123");
        room.setPlayer1(playerX);
        room.setPlayer2(playerO);
        when(roomService.getRoom("ABC123")).thenReturn(room);

        BroadcastOperations ops = mock(BroadcastOperations.class);
        when(ops.getClients()).thenReturn(List.of(playerX, playerO));
        when(server.getRoomOperations("ABC123")).thenReturn(ops);

        socketService.sendMessage("abc123", "get_message", outsider, "spoofed message");

        verify(playerX, never()).sendEvent(eq("get_message"), any());
        verify(playerO, never()).sendEvent(eq("get_message"), any());
        ArgumentCaptor<Message> errCaptor = ArgumentCaptor.forClass(Message.class);
        verify(outsider).sendEvent(eq("error"), errCaptor.capture());
        assertEquals("You are not in this room", errCaptor.getValue().getMessage());
    }

    @Test
    void sendMessageRejectsNonExistentRoom() {
        SocketIOClient sender = mockClient();
        when(roomService.getRoom("ZZZZZZ")).thenReturn(null);

        socketService.sendMessage("ZZZZZZ", "get_message", sender, "hello");

        ArgumentCaptor<Message> errCaptor = ArgumentCaptor.forClass(Message.class);
        verify(sender).sendEvent(eq("error"), errCaptor.capture());
        assertEquals("Room does not exist", errCaptor.getValue().getMessage());
    }

    @Test
    void sendMessageRelaysToOpponentWithAuthoritativeIdentityWhenMember() {
        SocketIOClient playerX = mockClient();
        SocketIOClient playerO = mockClient();

        Room room = new Room("ABC123");
        room.setPlayer1(playerX);
        room.setPlayer2(playerO);
        room.setPlayerXDisplayName("Alice");
        room.setPlayerXAvatarUrl("https://lh3.googleusercontent.com/alice");
        when(roomService.getRoom("ABC123")).thenReturn(room);

        BroadcastOperations ops = mock(BroadcastOperations.class);
        when(ops.getClients()).thenReturn(List.of(playerX, playerO));
        when(server.getRoomOperations("ABC123")).thenReturn(ops);

        socketService.sendMessage("abc123", "get_message", playerX, "good luck!");

        verify(playerX, never()).sendEvent(eq("get_message"), any());
        ArgumentCaptor<Message> msgCaptor = ArgumentCaptor.forClass(Message.class);
        verify(playerO).sendEvent(eq("get_message"), msgCaptor.capture());
        assertEquals("good luck!", msgCaptor.getValue().getMessage());
        assertEquals("Alice", msgCaptor.getValue().getSenderName());
        assertEquals("X", msgCaptor.getValue().getSenderRole());
        assertEquals("https://lh3.googleusercontent.com/alice", msgCaptor.getValue().getSenderAvatarUrl());
    }

    @Test
    void sendMessageRejectsBlankOversizedAndControlCharacterPayloads() {
        SocketIOClient playerX = mockClient();
        SocketIOClient playerO = mockClient();

        Room room = new Room("ABC123");
        room.setPlayer1(playerX);
        room.setPlayer2(playerO);
        when(roomService.getRoom("ABC123")).thenReturn(room);

        BroadcastOperations ops = mock(BroadcastOperations.class);
        when(ops.getClients()).thenReturn(List.of(playerX, playerO));
        when(server.getRoomOperations("ABC123")).thenReturn(ops);

        socketService.sendMessage("ABC123", "get_message", playerX, "   ");
        socketService.sendMessage("ABC123", "get_message", playerX, "a".repeat(SocketService.MAX_CHAT_MESSAGE_LENGTH + 1));
        socketService.sendMessage("ABC123", "get_message", playerX, "hello\u0000world");

        verify(playerO, never()).sendEvent(eq("get_message"), any());
        verify(playerX, org.mockito.Mockito.times(3)).sendEvent(eq("error"), any(Message.class));
    }

    @Test
    void setAlmostWonRejectedWhenDisabled() {
        SocketService lockedService = new SocketService(roomService, server, false);
        SocketIOClient playerX = mockClient();

        lockedService.setAlmostWon("ABC123", playerX);

        verify(roomService, never()).getRoom(any());
        ArgumentCaptor<Message> errCaptor = ArgumentCaptor.forClass(Message.class);
        verify(playerX).sendEvent(eq("error"), errCaptor.capture());
        assertEquals("Debug test state is disabled", errCaptor.getValue().getMessage());
    }
}
