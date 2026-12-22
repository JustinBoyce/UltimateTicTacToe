import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  ActivityIndicator,
  Alert,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  View,
} from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import type {
  BoardState,
  ChatEntry,
  GameMode,
  PlayerRole,
  RoomStatus,
} from '../types';
import {
  getLastOpponentMove,
  getMetaWinningLine,
  isGameTerminal,
  isMetaDraw,
  POSITION_LABELS,
} from '../game/gameUtils';
import { colors, radius, spacing } from '../theme/tokens';
import { hapticSelection, hapticTap } from '../utils/haptics';
import { UltimateBoard } from './UltimateBoard';
import { WaitingRoomCard } from './WaitingRoomCard';
import { ChatModal } from './ChatModal';
import { HistoryModal } from './HistoryModal';

interface GameScreenProps {
  isConnected: boolean;
  currentRoom: string;
  playerRole: PlayerRole;
  roomStatus: RoomStatus | null;
  gameMode: GameMode;
  gameHistory: BoardState[];
  chatMessages: ChatEntry[];
  unreadChatCount: number;
  onMakeMove: (squareIndex: number, boardIndex: number) => void;
  onResetBoard: () => void;
  onLeaveRoom: () => void;
  onSendMessage: (text: string) => void;
  onChatOpenChange: (open: boolean) => void;
}

function calculateEffectiveStepNumber(
  historyLength: number,
  userStepNumber: number | null
): number {
  const latestStep = Math.max(0, historyLength - 1);
  if (userStepNumber !== null) {
    return Math.max(0, Math.min(userStepNumber, latestStep));
  }
  return latestStep;
}

export function GameScreen({
  isConnected,
  currentRoom,
  playerRole,
  roomStatus,
  gameMode,
  gameHistory,
  chatMessages,
  unreadChatCount,
  onMakeMove,
  onResetBoard,
  onLeaveRoom,
  onSendMessage,
  onChatOpenChange,
}: GameScreenProps) {
  const [userStepNumber, setUserStepNumber] = useState<number | null>(null);
  const [chatOpen, setChatOpen] = useState(false);
  const [historyOpen, setHistoryOpen] = useState(false);
  const prevHistoryLengthRef = useRef<number>(gameHistory.length);

  const isAiGame = gameMode === 'AI';

  useEffect(() => {
    if (
      gameHistory.length <= 1 ||
      gameHistory.length < prevHistoryLengthRef.current
    ) {
      setUserStepNumber(null);
    }
    prevHistoryLengthRef.current = gameHistory.length;
  }, [gameHistory.length]);

  useEffect(() => {
    setUserStepNumber(null);
    setChatOpen(false);
    setHistoryOpen(false);
    onChatOpenChange(false);
  }, [currentRoom, onChatOpenChange]);

  const effectiveStepNumber = useMemo(
    () => calculateEffectiveStepNumber(gameHistory.length, userStepNumber),
    [gameHistory.length, userStepNumber]
  );

  const totalMoves = Math.max(0, gameHistory.length - 1);
  const atLatestStep = effectiveStepNumber === totalMoves;
  const currentViewedBoard = gameHistory[effectiveStepNumber];
  const latestBoard = gameHistory[totalMoves];

  const winInfo = useMemo(
    () => getMetaWinningLine(currentViewedBoard.bigSquares),
    [currentViewedBoard.bigSquares]
  );
  const winner = winInfo?.winner ?? null;
  const isDraw = !winner && isMetaDraw(currentViewedBoard.bigSquares);
  const terminalAtEnd = isGameTerminal(latestBoard);

  const lastOpponentMove = useMemo(
    () => getLastOpponentMove(gameHistory, effectiveStepNumber, playerRole),
    [gameHistory, effectiveStepNumber, playerRole]
  );

  const isOpponentDisconnected = roomStatus === 'WAITING_RECONNECT';
  const isPlayerTurn =
    playerRole === 'X' ? currentViewedBoard.xIsNext : !currentViewedBoard.xIsNext;
  const canMakeMove =
    roomStatus === 'IN_PROGRESS' &&
    isConnected &&
    atLatestStep &&
    isPlayerTurn &&
    !winner &&
    !isDraw;

  if (roomStatus === 'WAITING_FOR_PLAYER') {
    return (
      <WaitingRoomCard
        roomCode={currentRoom}
        playerRole={playerRole}
        onLeaveRoom={onLeaveRoom}
      />
    );
  }

  const handleSelectStep = (step: number) => {
    hapticSelection();
    if (step >= totalMoves) {
      setUserStepNumber(null);
    } else {
      setUserStepNumber(Math.max(0, step));
    }
  };

  const handlePressCell = (squareIndex: number, boardIndex: number) => {
    if (!canMakeMove) return;
    onMakeMove(squareIndex, boardIndex);
  };

  const handleOpenChat = () => {
    hapticSelection();
    setChatOpen(true);
    onChatOpenChange(true);
  };

  const handleCloseChat = () => {
    setChatOpen(false);
    onChatOpenChange(false);
  };

  const handleConfirmReset = () => {
    hapticTap();
    if (terminalAtEnd || totalMoves === 0) {
      setUserStepNumber(null);
      onResetBoard();
      return;
    }
    Alert.alert(
      'Reset Board?',
      'This starts a fresh game from move 0 for both players.',
      [
        { text: 'Cancel', style: 'cancel' },
        {
          text: 'Reset',
          style: 'destructive',
          onPress: () => {
            setUserStepNumber(null);
            onResetBoard();
          },
        },
      ]
    );
  };

  const handleConfirmLeave = () => {
    hapticTap();
    if (terminalAtEnd || isAiGame) {
      onLeaveRoom();
      return;
    }
    Alert.alert(
      'Leave Room?',
      'Leaving closes this room for both players.',
      [
        { text: 'Stay', style: 'cancel' },
        {
          text: 'Leave Room',
          style: 'destructive',
          onPress: onLeaveRoom,
        },
      ]
    );
  };

  const activeMark = currentViewedBoard.xIsNext ? 'X' : 'O';
  const targetHint =
    currentViewedBoard.availableBoard === 4
      ? 'Play anywhere'
      : `Play in ${POSITION_LABELS[currentViewedBoard.availableBoard]}`;

  return (
    <View style={styles.root}>
      <ScrollView
        contentContainerStyle={styles.scrollContent}
        showsVerticalScrollIndicator={false}
      >
        {/* Status / Turn Banner */}
        {isOpponentDisconnected ? (
          <View style={[styles.banner, styles.bannerWarning]}>
            <ActivityIndicator size="small" color="#B45309" />
            <Text style={styles.bannerWarningText}>
              Opponent disconnected — waiting up to 60s…
            </Text>
          </View>
        ) : !atLatestStep ? (
          <View style={[styles.banner, styles.bannerReplay]}>
            <Ionicons name="time-outline" size={18} color={colors.oPrimary} />
            <Text style={styles.bannerReplayText}>
              Viewing Move #{effectiveStepNumber} of {totalMoves}
            </Text>
            <Pressable
              onPress={() => handleSelectStep(totalMoves)}
              style={styles.liveChip}
            >
              <Text style={styles.liveChipText}>Back to Live</Text>
            </Pressable>
          </View>
        ) : winner ? (
          <View
            style={[
              styles.banner,
              playerRole === winner ? styles.bannerWin : styles.bannerLoss,
            ]}
          >
            <Ionicons
              name={playerRole === winner ? 'trophy' : 'flag-outline'}
              size={19}
              color={
                playerRole === winner ? colors.success : colors.inkSecondary
              }
            />
            <Text style={styles.bannerTitle}>
              {playerRole === winner
                ? `You Won as ${winner}!`
                : `${isAiGame ? 'Computer' : `Player ${winner}`} Won`}
            </Text>
          </View>
        ) : isDraw ? (
          <View style={[styles.banner, styles.bannerNeutral]}>
            <Ionicons
              name="remove-circle-outline"
              size={19}
              color={colors.inkSecondary}
            />
            <Text style={styles.bannerTitle}>Draw — No Winner</Text>
          </View>
        ) : (
          <View
            style={[
              styles.banner,
              isPlayerTurn
                ? activeMark === 'X'
                  ? styles.bannerTurnX
                  : styles.bannerTurnO
                : styles.bannerWaiting,
            ]}
          >
            <View style={styles.turnLeft}>
              {!isPlayerTurn && isAiGame ? (
                <ActivityIndicator
                  size="small"
                  color={colors.inkSecondary}
                />
              ) : (
                <View
                  style={[
                    styles.turnBadge,
                    {
                      backgroundColor:
                        activeMark === 'X' ? colors.xPrimary : colors.oPrimary,
                    },
                  ]}
                >
                  <Text style={styles.turnBadgeText}>{activeMark}</Text>
                </View>
              )}
              <Text style={styles.bannerTitle}>
                {isPlayerTurn
                  ? 'Your Turn'
                  : isAiGame
                    ? 'Computer thinking…'
                    : "Opponent's Turn"}
              </Text>
            </View>
            {isPlayerTurn ? (
              <View style={styles.hintChip}>
                <Text style={styles.hintChipText}>{targetHint}</Text>
              </View>
            ) : null}
          </View>
        )}

        {/* Main 9x9 Ultimate Board */}
        <UltimateBoard
          board={currentViewedBoard}
          canMakeMove={canMakeMove}
          lastOpponentMove={lastOpponentMove}
          winningLine={winInfo?.line ?? null}
          onPressCell={handlePressCell}
        />

        {/* Inline History Scrubber */}
        {totalMoves > 0 ? (
          <View style={styles.historyBar}>
            <Pressable
              onPress={() => handleSelectStep(0)}
              disabled={effectiveStepNumber === 0}
              style={({ pressed }) => [
                styles.stepBtn,
                effectiveStepNumber === 0 && styles.stepBtnDisabled,
                pressed && styles.pressed,
              ]}
              accessibilityLabel="Jump to game start"
            >
              <Ionicons
                name="play-skip-back"
                size={15}
                color={colors.ink}
              />
            </Pressable>

            <Pressable
              onPress={() => handleSelectStep(effectiveStepNumber - 1)}
              disabled={effectiveStepNumber === 0}
              style={({ pressed }) => [
                styles.stepBtn,
                effectiveStepNumber === 0 && styles.stepBtnDisabled,
                pressed && styles.pressed,
              ]}
              accessibilityLabel="Previous move"
            >
              <Ionicons name="chevron-back" size={18} color={colors.ink} />
            </Pressable>

            <Pressable
              onPress={() => {
                hapticSelection();
                setHistoryOpen(true);
              }}
              style={({ pressed }) => [
                styles.stepPill,
                pressed && styles.pressed,
              ]}
              accessibilityLabel="Open full move history"
            >
              <Ionicons
                name="list-outline"
                size={14}
                color={colors.inkSecondary}
              />
              <Text style={styles.stepPillText}>
                Move {effectiveStepNumber}/{totalMoves}
                {atLatestStep ? ' · Live' : ''}
              </Text>
            </Pressable>

            <Pressable
              onPress={() => handleSelectStep(effectiveStepNumber + 1)}
              disabled={atLatestStep}
              style={({ pressed }) => [
                styles.stepBtn,
                atLatestStep && styles.stepBtnDisabled,
                pressed && styles.pressed,
              ]}
              accessibilityLabel="Next move"
            >
              <Ionicons
                name="chevron-forward"
                size={18}
                color={colors.ink}
              />
            </Pressable>

            <Pressable
              onPress={() => handleSelectStep(totalMoves)}
              disabled={atLatestStep}
              style={({ pressed }) => [
                styles.stepBtn,
                atLatestStep && styles.stepBtnDisabled,
                pressed && styles.pressed,
              ]}
              accessibilityLabel="Jump to latest move"
            >
              <Ionicons
                name="play-skip-forward"
                size={15}
                color={colors.ink}
              />
            </Pressable>
          </View>
        ) : null}

        {/* Post-Game Actions */}
        {terminalAtEnd && atLatestStep ? (
          <View style={styles.postGameCard}>
            <Pressable
              onPress={() => {
                hapticTap();
                setUserStepNumber(null);
                onResetBoard();
              }}
              style={({ pressed }) => [
                styles.playAgainBtn,
                pressed && styles.pressed,
              ]}
            >
              <Ionicons
                name="refresh"
                size={18}
                color={colors.inkInverse}
              />
              <Text style={styles.playAgainText}>Play Again</Text>
            </Pressable>

            <Pressable
              onPress={() => {
                hapticTap();
                onLeaveRoom();
              }}
              style={({ pressed }) => [
                styles.lobbyBtn,
                pressed && styles.pressed,
              ]}
            >
              <Text style={styles.lobbyBtnText}>Back to Lobby</Text>
            </Pressable>
          </View>
        ) : null}
      </ScrollView>

      {/* Bottom Action Dock */}
      <View style={styles.dock}>
        {!isAiGame ? (
          <Pressable
            onPress={handleOpenChat}
            style={({ pressed }) => [
              styles.dockButton,
              pressed && styles.pressed,
            ]}
          >
            <View style={styles.chatIconWrap}>
              <Ionicons
                name="chatbubble-ellipses-outline"
                size={19}
                color={colors.ink}
              />
              {unreadChatCount > 0 ? (
                <View style={styles.unreadBadge}>
                  <Text style={styles.unreadBadgeText}>
                    {unreadChatCount > 9 ? '9+' : unreadChatCount}
                  </Text>
                </View>
              ) : null}
            </View>
            <Text style={styles.dockLabel}>Chat</Text>
          </Pressable>
        ) : null}

        <Pressable
          onPress={handleConfirmReset}
          disabled={!isConnected}
          style={({ pressed }) => [
            styles.dockButton,
            !isConnected && styles.stepBtnDisabled,
            pressed && styles.pressed,
          ]}
        >
          <Ionicons name="refresh-outline" size={19} color={colors.ink} />
          <Text style={styles.dockLabel}>Reset</Text>
        </Pressable>

        <Pressable
          onPress={handleConfirmLeave}
          style={({ pressed }) => [
            styles.dockButton,
            pressed && styles.pressed,
          ]}
        >
          <Ionicons name="exit-outline" size={19} color={colors.danger} />
          <Text style={[styles.dockLabel, { color: colors.danger }]}>
            Leave
          </Text>
        </Pressable>
      </View>

      {/* Native iOS Sheet Modals */}
      {!isAiGame ? (
        <ChatModal
          visible={chatOpen}
          messages={chatMessages}
          disabled={!isConnected}
          onSend={onSendMessage}
          onClose={handleCloseChat}
        />
      ) : null}

      <HistoryModal
        visible={historyOpen}
        history={gameHistory}
        currentStep={effectiveStepNumber}
        onSelectStep={(step) => {
          handleSelectStep(step);
          setHistoryOpen(false);
        }}
        onClose={() => setHistoryOpen(false)}
      />
    </View>
  );
}

const styles = StyleSheet.create({
  root: {
    flex: 1,
  },
  scrollContent: {
    paddingHorizontal: spacing.md,
    paddingTop: spacing.xs,
    paddingBottom: spacing.lg,
    alignItems: 'center',
    gap: spacing.md,
  },
  banner: {
    width: '100%',
    maxWidth: 460,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 10,
    borderRadius: radius.md,
    borderWidth: 1,
    paddingHorizontal: 14,
    paddingVertical: 11,
  },
  bannerTurnX: {
    backgroundColor: colors.xSoft,
    borderColor: colors.xBorder,
  },
  bannerTurnO: {
    backgroundColor: colors.oSoft,
    borderColor: colors.oBorder,
  },
  bannerWaiting: {
    backgroundColor: colors.surface,
    borderColor: colors.border,
  },
  bannerWin: {
    backgroundColor: colors.successSoft,
    borderColor: '#A7F3D0',
    justifyContent: 'center',
  },
  bannerLoss: {
    backgroundColor: colors.surface,
    borderColor: colors.borderStrong,
    justifyContent: 'center',
  },
  bannerNeutral: {
    backgroundColor: colors.surfaceMuted,
    borderColor: colors.borderStrong,
    justifyContent: 'center',
  },
  bannerWarning: {
    backgroundColor: colors.warningSoft,
    borderColor: colors.warningBorder,
    justifyContent: 'center',
  },
  bannerWarningText: {
    fontSize: 13,
    fontWeight: '700',
    color: '#92400E',
    flexShrink: 1,
  },
  bannerReplay: {
    backgroundColor: colors.oSoft,
    borderColor: colors.oBorder,
  },
  bannerReplayText: {
    flex: 1,
    fontSize: 13,
    fontWeight: '700',
    color: colors.ink,
  },
  liveChip: {
    backgroundColor: colors.oPrimary,
    borderRadius: radius.pill,
    paddingHorizontal: 11,
    paddingVertical: 5,
  },
  liveChipText: {
    fontSize: 12,
    fontWeight: '700',
    color: colors.inkInverse,
  },
  turnLeft: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 9,
  },
  turnBadge: {
    width: 24,
    height: 24,
    borderRadius: 7,
    alignItems: 'center',
    justifyContent: 'center',
  },
  turnBadgeText: {
    color: colors.inkInverse,
    fontSize: 13,
    fontWeight: '900',
  },
  bannerTitle: {
    fontSize: 15,
    fontWeight: '800',
    color: colors.ink,
  },
  hintChip: {
    backgroundColor: 'rgba(255,255,255,0.85)',
    borderRadius: radius.pill,
    borderWidth: 1,
    borderColor: colors.border,
    paddingHorizontal: 10,
    paddingVertical: 4,
  },
  hintChipText: {
    fontSize: 12,
    fontWeight: '700',
    color: colors.inkSecondary,
  },
  historyBar: {
    width: '100%',
    maxWidth: 460,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    backgroundColor: colors.surface,
    borderColor: colors.border,
    borderWidth: 1,
    borderRadius: radius.md,
    paddingHorizontal: 6,
    paddingVertical: 6,
    gap: 4,
  },
  stepBtn: {
    width: 36,
    height: 34,
    borderRadius: radius.sm,
    alignItems: 'center',
    justifyContent: 'center',
    backgroundColor: colors.surfaceSubtle,
  },
  stepBtnDisabled: {
    opacity: 0.35,
  },
  stepPill: {
    flex: 1,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 6,
    paddingVertical: 7,
    borderRadius: radius.sm,
    backgroundColor: colors.surfaceMuted,
  },
  stepPillText: {
    fontSize: 13,
    fontWeight: '700',
    color: colors.ink,
  },
  postGameCard: {
    width: '100%',
    maxWidth: 460,
    flexDirection: 'row',
    gap: 10,
  },
  playAgainBtn: {
    flex: 1,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 7,
    backgroundColor: colors.brand,
    borderRadius: radius.md,
    paddingVertical: 14,
  },
  playAgainText: {
    color: colors.inkInverse,
    fontSize: 15,
    fontWeight: '700',
  },
  lobbyBtn: {
    flex: 1,
    alignItems: 'center',
    justifyContent: 'center',
    backgroundColor: colors.surface,
    borderColor: colors.borderStrong,
    borderWidth: 1,
    borderRadius: radius.md,
    paddingVertical: 14,
  },
  lobbyBtnText: {
    color: colors.ink,
    fontSize: 15,
    fontWeight: '700',
  },
  dock: {
    flexDirection: 'row',
    backgroundColor: colors.surface,
    borderTopWidth: 1,
    borderTopColor: colors.border,
    paddingHorizontal: spacing.md,
    paddingTop: 8,
    paddingBottom: 6,
    gap: 8,
  },
  dockButton: {
    flex: 1,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 6,
    backgroundColor: colors.surfaceSubtle,
    borderRadius: radius.md,
    paddingVertical: 10,
  },
  dockLabel: {
    fontSize: 13,
    fontWeight: '700',
    color: colors.ink,
  },
  chatIconWrap: {
    position: 'relative',
  },
  unreadBadge: {
    position: 'absolute',
    top: -6,
    right: -8,
    minWidth: 17,
    height: 17,
    borderRadius: 9,
    backgroundColor: colors.xPrimary,
    alignItems: 'center',
    justifyContent: 'center',
    paddingHorizontal: 4,
  },
  unreadBadgeText: {
    color: colors.inkInverse,
    fontSize: 10,
    fontWeight: '800',
  },
  pressed: {
    opacity: 0.7,
  },
});
