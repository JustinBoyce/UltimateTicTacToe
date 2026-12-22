import React, { useState } from 'react';
import {
  ActivityIndicator,
  Pressable,
  Share,
  StyleSheet,
  Text,
  View,
} from 'react-native';
import * as Clipboard from 'expo-clipboard';
import { Ionicons } from '@expo/vector-icons';
import type { PlayerRole } from '../types';
import { formatRoomIdForDisplay } from '../utils/roomId';
import { colors, radius, spacing } from '../theme/tokens';
import { hapticSelection, hapticSuccess, hapticTap } from '../utils/haptics';

interface WaitingRoomCardProps {
  roomCode: string;
  playerRole: PlayerRole;
  onLeaveRoom: () => void;
}

export function WaitingRoomCard({
  roomCode,
  playerRole,
  onLeaveRoom,
}: WaitingRoomCardProps) {
  const [copied, setCopied] = useState(false);

  const handleCopy = async () => {
    await Clipboard.setStringAsync(roomCode);
    hapticSuccess();
    setCopied(true);
    setTimeout(() => setCopied(false), 2000);
  };

  const handleShare = async () => {
    hapticSelection();
    try {
      await Share.share({
        message: `Play Ultimate Tic Tac Toe with me! Enter room code: ${roomCode}`,
      });
    } catch {
      // User dismissed native share sheet
    }
  };

  return (
    <View style={styles.wrapper}>
      <View style={styles.card}>
        <View style={styles.spinnerRow}>
          <ActivityIndicator size="small" color={colors.oPrimary} />
          <Text style={styles.waitingLabel}>Waiting for opponent…</Text>
        </View>

        <Text style={styles.heading}>Share Your Room Code</Text>
        <Text style={styles.subtext}>
          Send this code to a friend so they can join as Player{' '}
          {playerRole === 'X' ? 'O' : 'X'}. The game begins as soon as they
          enter.
        </Text>

        <Pressable
          onPress={handleCopy}
          style={({ pressed }) => [
            styles.codeBox,
            pressed && styles.pressed,
          ]}
          accessibilityLabel="Copy room code"
        >
          <Text style={styles.codeText}>
            {formatRoomIdForDisplay(roomCode)}
          </Text>
          <Text style={styles.tapHint}>
            {copied ? 'Copied to clipboard!' : 'Tap to copy'}
          </Text>
        </Pressable>

        <View style={styles.buttonRow}>
          <Pressable
            onPress={handleCopy}
            style={({ pressed }) => [
              styles.secondaryButton,
              pressed && styles.pressed,
            ]}
          >
            <Ionicons
              name={copied ? 'checkmark-circle' : 'copy-outline'}
              size={18}
              color={copied ? colors.success : colors.ink}
            />
            <Text style={styles.secondaryButtonText}>
              {copied ? 'Copied' : 'Copy Code'}
            </Text>
          </Pressable>

          <Pressable
            onPress={handleShare}
            style={({ pressed }) => [
              styles.primaryButton,
              pressed && styles.pressed,
            ]}
          >
            <Ionicons
              name="share-outline"
              size={18}
              color={colors.inkInverse}
            />
            <Text style={styles.primaryButtonText}>Share Invite</Text>
          </Pressable>
        </View>
      </View>

      <Pressable
        onPress={() => {
          hapticTap();
          onLeaveRoom();
        }}
        style={({ pressed }) => [
          styles.leaveButton,
          pressed && styles.pressed,
        ]}
      >
        <Ionicons name="exit-outline" size={18} color={colors.danger} />
        <Text style={styles.leaveButtonText}>Cancel & Leave Room</Text>
      </Pressable>
    </View>
  );
}

const styles = StyleSheet.create({
  wrapper: {
    flex: 1,
    justifyContent: 'center',
    paddingHorizontal: spacing.lg,
    gap: spacing.lg,
  },
  card: {
    backgroundColor: colors.surface,
    borderRadius: radius.xl,
    borderWidth: 1,
    borderColor: colors.border,
    padding: spacing.xl,
    alignItems: 'center',
    gap: spacing.md,
    shadowColor: colors.ink,
    shadowOffset: { width: 0, height: 4 },
    shadowOpacity: 0.07,
    shadowRadius: 12,
    elevation: 3,
  },
  spinnerRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
    backgroundColor: colors.oSoft,
    borderColor: colors.oBorder,
    borderWidth: 1,
    borderRadius: radius.pill,
    paddingHorizontal: 14,
    paddingVertical: 6,
  },
  waitingLabel: {
    fontSize: 13,
    fontWeight: '700',
    color: colors.oPrimary,
  },
  heading: {
    fontSize: 22,
    fontWeight: '800',
    color: colors.ink,
    textAlign: 'center',
    marginTop: 4,
  },
  subtext: {
    fontSize: 14,
    color: colors.inkSecondary,
    textAlign: 'center',
    lineHeight: 20,
  },
  codeBox: {
    width: '100%',
    backgroundColor: colors.surfaceSubtle,
    borderColor: colors.borderStrong,
    borderWidth: 1.5,
    borderStyle: 'dashed',
    borderRadius: radius.lg,
    paddingVertical: 20,
    alignItems: 'center',
    gap: 6,
    marginVertical: 4,
  },
  codeText: {
    fontSize: 34,
    fontWeight: '900',
    color: colors.ink,
    letterSpacing: 5,
  },
  tapHint: {
    fontSize: 12,
    fontWeight: '600',
    color: colors.inkMuted,
  },
  buttonRow: {
    flexDirection: 'row',
    gap: 10,
    width: '100%',
    marginTop: 4,
  },
  secondaryButton: {
    flex: 1,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 6,
    backgroundColor: colors.surfaceMuted,
    borderRadius: radius.md,
    paddingVertical: 13,
  },
  secondaryButtonText: {
    fontSize: 14,
    fontWeight: '700',
    color: colors.ink,
  },
  primaryButton: {
    flex: 1,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 6,
    backgroundColor: colors.brand,
    borderRadius: radius.md,
    paddingVertical: 13,
  },
  primaryButtonText: {
    fontSize: 14,
    fontWeight: '700',
    color: colors.inkInverse,
  },
  leaveButton: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 8,
    paddingVertical: 12,
  },
  leaveButtonText: {
    fontSize: 14,
    fontWeight: '700',
    color: colors.danger,
  },
  pressed: {
    opacity: 0.72,
  },
});
