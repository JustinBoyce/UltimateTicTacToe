package com.uttt.utttapi.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import com.uttt.utttapi.room.Room;
import com.uttt.utttapi.room.RoomStatus;

class RoomPersistenceServiceTest {

    private RoomRepository roomRepository;
    private RoomMapper roomMapper;
    private PlatformTransactionManager transactionManager;
    private RoomPersistenceService service;

    @BeforeEach
    void setUp() {
        roomRepository = mock(RoomRepository.class);
        roomMapper = new RoomMapper();
        transactionManager = mock(PlatformTransactionManager.class);
        when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenAnswer(inv -> new SimpleTransactionStatus());
        service = new RoomPersistenceService(roomRepository, roomMapper, transactionManager);
    }

    @Test
    void saveRoomUsesSingleDirectUpdateWhenVersionMatches() {
        RoomEntity entity = roomMapper.toNewEntity("ABC123", null);
        entity.setId(42L);
        entity.setVersion(3L);
        Room room = roomMapper.toRoom(entity);
        room.setStatus(RoomStatus.IN_PROGRESS);

        when(roomRepository.updateRoomIfVersionMatches(
                eq(42L), eq(3L), eq(RoomStatus.IN_PROGRESS),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), anyInt(), anyBoolean(), any(), any(), any()))
                .thenReturn(1);

        Room saved = service.saveRoom(room);

        assertEquals(RoomStatus.IN_PROGRESS, saved.getStatus());
        assertEquals(4L, saved.getVersion());
        verify(roomRepository, never()).findById(any());
        verify(roomRepository, never()).saveAndFlush(any());
        verify(transactionManager, times(1)).commit(any());
    }

    @Test
    void saveRoomRetriesInNewTransactionAndSucceedsAfterOptimisticFailure() {
        RoomEntity entity = roomMapper.toNewEntity("ABC123", null);
        entity.setId(42L);
        entity.setVersion(0L);
        Room room = roomMapper.toRoom(entity);
        room.setStatus(RoomStatus.IN_PROGRESS);

        // Attempt 0 direct update misses due to version mismatch -> triggers retry via findById
        when(roomRepository.updateRoomIfVersionMatches(
                eq(42L), eq(0L), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), anyInt(), anyBoolean(), any(), any(), any()))
                .thenReturn(0);
        when(roomRepository.findById(42L)).thenReturn(Optional.of(entity));
        AtomicInteger fallbackAttempts = new AtomicInteger(0);
        when(roomRepository.saveAndFlush(any(RoomEntity.class))).thenAnswer(inv -> {
            fallbackAttempts.incrementAndGet();
            RoomEntity arg = inv.getArgument(0);
            arg.setVersion(2L);
            return arg;
        });

        Room saved = service.saveRoom(room);

        assertEquals(RoomStatus.IN_PROGRESS, saved.getStatus());
        assertEquals(2L, saved.getVersion());
        assertEquals(1, fallbackAttempts.get());
        verify(transactionManager, times(2)).getTransaction(any(TransactionDefinition.class));
        verify(transactionManager, times(1)).rollback(any());
        verify(transactionManager, times(1)).commit(any());
    }

    @Test
    void saveRoomThrowsAfterMaxOptimisticRetries() {
        RoomEntity entity = roomMapper.toNewEntity("ABC123", null);
        entity.setId(42L);
        entity.setVersion(0L);
        Room room = roomMapper.toRoom(entity);

        when(roomRepository.updateRoomIfVersionMatches(
                eq(42L), eq(0L), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), anyInt(), anyBoolean(), any(), any(), any()))
                .thenReturn(0);
        when(roomRepository.findById(42L)).thenReturn(Optional.of(entity));
        when(roomRepository.saveAndFlush(any(RoomEntity.class)))
                .thenThrow(new ObjectOptimisticLockingFailureException(RoomEntity.class, 42L));

        assertThrows(ObjectOptimisticLockingFailureException.class, () -> service.saveRoom(room));

        verify(transactionManager, times(3)).getTransaction(any(TransactionDefinition.class));
        verify(transactionManager, times(3)).rollback(any());
    }
}
