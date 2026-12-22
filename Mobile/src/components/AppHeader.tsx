import React, { useState } from 'react';
import { Pressable, Share, StyleSheet, Text, View } from 'react-native';
import * as Clipboard from 'expo-clipboard';
import { Ionicons } from '@expo/vector-icons';
import type { AiDifficulty, GameMode, PlayerRole } from '../types';
import { colors, radius, spacing } from '../theme/tokens';
import { formatRoomIdForDisplay } from '../utils/roomId';
import { hapticSelection, hapticSuccess } from '../utils/haptics';

interface AppHeaderProps {
  isConnected: boolean;
  isConnecting: boolean;
  isCustomServer: boolean;
  currentRoom: string | null;
  playerRole: PlayerRole;
  gameMode: GameMode;
  aiDifficulty: AiDifficulty | null;
  errorMessage: string | null;
  onDismissError: () => void;
  onOpenRules: () => void;
  onOpenServerSettings: () => void;
}

function formatDifficulty(difficulty: AiDifficulty | null): string {
  if (!difficulty) return '';
  return difficulty.charAt(0) + difficulty.slice(1).toLowerCase();
}

export function AppHeader({
  isConnected,
  isConnecting,
  isCustomServer,
  currentRoom,
  playerRole,
  gameMode,
  aiDifficulty,
  errorMessage,
  onDismissError,
  onOpenRules,
  onOpenServerSettings,
}: AppHeaderProps) {
  const [copied, setCopied] = useState(false);

  const handleCopyRoom = async () => {
    if (!currentRoom) return;
    await Clipboard.setStringAsync(currentRoom);
    hapticSuccess();
    setCopied(true);
    setTimeout(() => setCopied(false), 1800);
  };

  const handleShareRoom = async () => {
    if (!currentRoom) return;
    hapticSelection();
    try {
      await Share.share({
        message: `Join my Ultimate Tic Tac Toe game! Room code: ${currentRoom}`,
      });
    } catch {
      // User dismissed share sheet
    }
  };

  const connectionColor = isConnected
    ? colors.success
    : isConnecting
      ? colors.warning
      : colors.danger;

  return (
    <View style={styles.wrapper}>
      <View style={styles.topRow}>
        <View style={styles.leftCluster}>
          <View style={styles.connectionPill}>
            <View
              style={[
                styles.statusDot,
                { backgroundColor: connectionColor },
              ]}
            />
            <Text style={styles.connectionText}>
              {isConnected ? 'Live' : isConnecting ? 'Connecting' : 'Offline'}
            </Text>
          </View>

          {currentRoom ? (
            gameMode === 'AI' ? (
              <View style={styles.modeBadge}>
                <Ionicons
                  name="hardware-chip-outline"
                  size={13}
                  color={colors.inkSecondary}
                />
                <Text style={styles.modeBadgeText}>
                  vs AI{aiDifficulty ? ` · ${formatDifficulty(aiDifficulty)}` : ''}
                </Text>
              </View>
            ) : (
              <View style={styles.roomActions}>
                <Pressable
                  onPress={handleCopyRoom}
                  style={({ pressed }) => [
                    styles.roomCodePill,
                    pressed && styles.pressed,
                  ]}
                  accessibilityLabel="Copy room code"
                >
                  <Text style={styles.roomCodeText}>
                    {copied ? 'Copied!' : formatRoomIdForDisplay(currentRoom)}
                  </Text>
                  <Ionicons
                    name={copied ? 'checkmark' : 'copy-outline'}
                    size={13}
                    color={copied ? colors.success : colors.inkSecondary}
                  />
                </Pressable>
                <Pressable
                  onPress={handleShareRoom}
                  style={({ pressed }) => [
                    styles.miniIconButton,
                    pressed && styles.pressed,
                  ]}
                  accessibilityLabel="Share room code"
                >
                  <Ionicons
                    name="share-outline"
                    size={16}
                    color={colors.ink}
                  />
                </Pressable>
              </View>
            )
          ) : null}

          {playerRole ? (
            <View
              style={[
                styles.rolePill,
                {
                  backgroundColor:
                    playerRole === 'X' ? colors.xSoft : colors.oSoft,
                  borderColor:
                    playerRole === 'X' ? colors.xBorder : colors.oBorder,
                },
              ]}
            >
              <Text
                style={[
                  styles.roleText,
                  {
                    color:
                      playerRole === 'X' ? colors.xPrimary : colors.oPrimary,
                  },
                ]}
              >
                You: {playerRole}
              </Text>
            </View>
          ) : null}
        </View>

        <View style={styles.rightCluster}>
          <Pressable
            onPress={() => {
              hapticSelection();
              onOpenRules();
            }}
            style={({ pressed }) => [
              styles.iconButton,
              pressed && styles.pressed,
            ]}
            accessibilityLabel="How to play"
          >
            <Ionicons
              name="help-circle-outline"
              size={22}
              color={colors.inkSecondary}
            />
          </Pressable>

          <Pressable
            onPress={() => {
              hapticSelection();
              onOpenServerSettings();
            }}
            style={({ pressed }) => [
              styles.iconButton,
              pressed && styles.pressed,
            ]}
            accessibilityLabel="Server settings"
          >
            <Ionicons
              name="server-outline"
              size={20}
              color={isCustomServer ? colors.brandAccent : colors.inkSecondary}
            />
            {isCustomServer ? <View style={styles.customDot} /> : null}
          </Pressable>
        </View>
      </View>

      {errorMessage ? (
        <Pressable
          onPress={onDismissError}
          style={styles.errorBanner}
          accessibilityRole="alert"
        >
          <Ionicons name="alert-circle" size={17} color={colors.danger} />
          <Text style={styles.errorText} numberOfLines={2}>
            {errorMessage}
          </Text>
          <Ionicons name="close" size={16} color={colors.danger} />
        </Pressable>
      ) : null}
    </View>
  );
}

const styles = StyleSheet.create({
  wrapper: {
    paddingHorizontal: spacing.md,
    paddingTop: spacing.xs,
    paddingBottom: spacing.xs,
    gap: spacing.xs,
  },
  topRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    minHeight: 40,
  },
  leftCluster: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 6,
    flexShrink: 1,
    flexWrap: 'wrap',
  },
  rightCluster: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 4,
  },
  connectionPill: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 5,
    backgroundColor: colors.surface,
    borderColor: colors.border,
    borderWidth: 1,
    borderRadius: radius.pill,
    paddingHorizontal: 9,
    paddingVertical: 5,
  },
  statusDot: {
    width: 7,
    height: 7,
    borderRadius: 4,
  },
  connectionText: {
    fontSize: 12,
    fontWeight: '600',
    color: colors.inkSecondary,
  },
  roomActions: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 4,
  },
  roomCodePill: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 5,
    backgroundColor: colors.surface,
    borderColor: colors.border,
    borderWidth: 1,
    borderRadius: radius.pill,
    paddingHorizontal: 10,
    paddingVertical: 5,
  },
  roomCodeText: {
    fontSize: 12,
    fontWeight: '800',
    color: colors.ink,
    letterSpacing: 0.8,
  },
  modeBadge: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 4,
    backgroundColor: colors.surface,
    borderColor: colors.border,
    borderWidth: 1,
    borderRadius: radius.pill,
    paddingHorizontal: 9,
    paddingVertical: 5,
  },
  modeBadgeText: {
    fontSize: 12,
    fontWeight: '700',
    color: colors.inkSecondary,
  },
  rolePill: {
    borderWidth: 1,
    borderRadius: radius.pill,
    paddingHorizontal: 9,
    paddingVertical: 4,
  },
  roleText: {
    fontSize: 12,
    fontWeight: '800',
  },
  miniIconButton: {
    width: 30,
    height: 30,
    borderRadius: 15,
    backgroundColor: colors.surface,
    borderColor: colors.border,
    borderWidth: 1,
    alignItems: 'center',
    justifyContent: 'center',
  },
  iconButton: {
    width: 36,
    height: 36,
    borderRadius: 18,
    alignItems: 'center',
    justifyContent: 'center',
    position: 'relative',
  },
  customDot: {
    position: 'absolute',
    top: 7,
    right: 7,
    width: 7,
    height: 7,
    borderRadius: 4,
    backgroundColor: colors.brandAccent,
  },
  pressed: {
    opacity: 0.65,
  },
  errorBanner: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
    backgroundColor: colors.dangerSoft,
    borderColor: colors.dangerBorder,
    borderWidth: 1,
    borderRadius: radius.md,
    paddingHorizontal: spacing.md,
    paddingVertical: 9,
  },
  errorText: {
    flex: 1,
    fontSize: 13,
    fontWeight: '600',
    color: colors.danger,
  },
});
