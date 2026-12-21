package com.uttt.utttapi.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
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
    void saveRoomRetriesInNewTransactionAndSucceedsAfterOptimisticFailure() {
        RoomEntity entity = roomMapper.toNewEntity("ABC123", null);
        entity.setId(42L);
        Room room = roomMapper.toRoom(entity);
        room.setStatus(RoomStatus.IN_PROGRESS);

        when(roomRepository.findById(42L)).thenReturn(Optional.of(entity));
        AtomicInteger attempts = new AtomicInteger(0);
        when(roomRepository.saveAndFlush(any(RoomEntity.class))).thenAnswer(inv -> {
            if (attempts.incrementAndGet() == 1) {
                throw new ObjectOptimisticLockingFailureException(RoomEntity.class, 42L);
            }
            return inv.getArgument(0);
        });

        Room saved = service.saveRoom(room);

        assertEquals(RoomStatus.IN_PROGRESS, saved.getStatus());
        assertEquals(2, attempts.get());
        verify(transactionManager, times(2)).getTransaction(any(TransactionDefinition.class));
        verify(transactionManager, times(1)).rollback(any());
        verify(transactionManager, times(1)).commit(any());
    }

    @Test
    void saveRoomThrowsAfterMaxOptimisticRetries() {
        RoomEntity entity = roomMapper.toNewEntity("ABC123", null);
        entity.setId(42L);
        Room room = roomMapper.toRoom(entity);

        when(roomRepository.findById(42L)).thenReturn(Optional.of(entity));
        when(roomRepository.saveAndFlush(any(RoomEntity.class)))
                .thenThrow(new ObjectOptimisticLockingFailureException(RoomEntity.class, 42L));

        assertThrows(ObjectOptimisticLockingFailureException.class, () -> service.saveRoom(room));

        verify(transactionManager, times(3)).getTransaction(any(TransactionDefinition.class));
        verify(transactionManager, times(3)).rollback(any());
    }
}
