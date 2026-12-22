import React, { useState } from 'react';
import {
  KeyboardAvoidingView,
  Platform,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  View,
} from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import type {
  AiDifficulty,
  CreateAiRoomPayload,
  JoinRoomPayload,
  PreferredRole,
} from '../types';
import {
  isValidRoomId,
  normalizeRoomId,
  ROOM_ID_LENGTH,
} from '../utils/roomId';
import { colors, radius, spacing } from '../theme/tokens';
import { hapticSelection, hapticTap } from '../utils/haptics';

interface LobbyScreenProps {
  isConnected: boolean;
  statusMessage: string;
  serverUrl: string;
  isCustomServer: boolean;
  onCreateRoom: () => void;
  onCreateAiRoom: (payload: CreateAiRoomPayload) => void;
  onJoinRoom: (payload: JoinRoomPayload) => void;
  onOpenRules: () => void;
  onOpenServerSettings: () => void;
  onReconnect: () => void;
}

const DIFFICULTIES: { value: AiDifficulty; label: string }[] = [
  { value: 'EASY', label: 'Easy' },
  { value: 'MEDIUM', label: 'Medium' },
  { value: 'HARD', label: 'Hard' },
];

const ROLES: { value: PreferredRole; label: string }[] = [
  { value: 'X', label: 'X · First' },
  { value: 'O', label: 'O · Second' },
  { value: 'RANDOM', label: 'Random' },
];

export function LobbyScreen({
  isConnected,
  statusMessage,
  serverUrl,
  isCustomServer,
  onCreateRoom,
  onCreateAiRoom,
  onJoinRoom,
  onOpenRules,
  onOpenServerSettings,
  onReconnect,
}: LobbyScreenProps) {
  const [joinCode, setJoinCode] = useState('');
  const [difficulty, setDifficulty] = useState<AiDifficulty>('MEDIUM');
  const [preferredRole, setPreferredRole] = useState<PreferredRole>('X');

  const disabled = !isConnected;
  const normalizedCode = normalizeRoomId(joinCode);
  const canJoin = !disabled && isValidRoomId(normalizedCode);

  const handleJoin = () => {
    if (!canJoin) return;
    hapticTap();
    onJoinRoom({
      type: 'CLIENT',
      room: normalizedCode,
      message: 'Joining room',
    });
  };

  const handleCreate = () => {
    if (disabled) return;
    hapticTap();
    onCreateRoom();
  };

  const handleStartAi = () => {
    if (disabled) return;
    hapticTap();
    onCreateAiRoom({
      type: 'CLIENT',
      difficulty,
      preferredRole,
      message: 'Creating AI room',
    });
  };

  return (
    <KeyboardAvoidingView
      style={styles.flex}
      behavior={Platform.OS === 'ios' ? 'padding' : undefined}
    >
      <ScrollView
        contentContainerStyle={styles.scrollContent}
        keyboardShouldPersistTaps="handled"
        showsVerticalScrollIndicator={false}
      >
        {/* Hero */}
        <View style={styles.hero}>
          <View style={styles.emblem}>
            {['X', '', 'O', '', 'X', '', 'O', '', 'X'].map((mark, idx) => (
              <View key={idx} style={styles.emblemCell}>
                {mark ? (
                  <Text
                    style={[
                      styles.emblemText,
                      {
                        color:
                          mark === 'X' ? colors.xPrimary : colors.oPrimary,
                      },
                    ]}
                  >
                    {mark}
                  </Text>
                ) : null}
              </View>
            ))}
          </View>
          <Text style={styles.title}>Ultimate Tic Tac Toe</Text>
          <Text style={styles.subtitle}>
            Win three mini-boards in a row. Every square sends your opponent.
          </Text>

          {!isConnected ? (
            <View style={styles.offlineBanner}>
              <Text style={styles.offlineText}>{statusMessage}</Text>
              <Pressable onPress={onReconnect} style={styles.retryChip}>
                <Text style={styles.retryChipText}>Retry</Text>
              </Pressable>
            </View>
          ) : null}
        </View>

        {/* PvP Card */}
        <View style={styles.card}>
          <View style={styles.cardHeader}>
            <Ionicons name="people" size={19} color={colors.xPrimary} />
            <Text style={styles.cardTitle}>Play with a Friend</Text>
          </View>

          <Pressable
            onPress={handleCreate}
            disabled={disabled}
            style={({ pressed }) => [
              styles.primaryButton,
              disabled && styles.buttonDisabled,
              pressed && !disabled && styles.buttonPressed,
            ]}
          >
            <Ionicons
              name="add-circle-outline"
              size={20}
              color={colors.inkInverse}
            />
            <Text style={styles.primaryButtonText}>Create Private Room</Text>
          </Pressable>

          <View style={styles.dividerRow}>
            <View style={styles.dividerLine} />
            <Text style={styles.dividerText}>OR JOIN WITH CODE</Text>
            <View style={styles.dividerLine} />
          </View>

          <View style={styles.joinRow}>
            <TextInput
              value={joinCode}
              onChangeText={(text) => setJoinCode(normalizeRoomId(text))}
              placeholder="ABC123"
              placeholderTextColor={colors.inkMuted}
              autoCapitalize="characters"
              autoCorrect={false}
              spellCheck={false}
              maxLength={ROOM_ID_LENGTH}
              returnKeyType="go"
              onSubmitEditing={handleJoin}
              editable={!disabled}
              style={styles.codeInput}
              accessibilityLabel="Room code"
            />
            <Pressable
              onPress={handleJoin}
              disabled={!canJoin}
              style={({ pressed }) => [
                styles.joinButton,
                !canJoin && styles.buttonDisabled,
                pressed && canJoin && styles.buttonPressed,
              ]}
            >
              <Text style={styles.joinButtonText}>Join</Text>
            </Pressable>
          </View>
        </View>

        {/* Play vs Computer Card */}
        <View style={styles.card}>
          <View style={styles.cardHeader}>
            <Ionicons
              name="hardware-chip"
              size={19}
              color={colors.oPrimary}
            />
            <Text style={styles.cardTitle}>Play vs Computer</Text>
          </View>

          <View style={styles.optionBlock}>
            <Text style={styles.optionLabel}>Difficulty</Text>
            <View style={styles.segmentedControl}>
              {DIFFICULTIES.map((opt) => {
                const selected = difficulty === opt.value;
                return (
                  <Pressable
                    key={opt.value}
                    onPress={() => {
                      hapticSelection();
                      setDifficulty(opt.value);
                    }}
                    disabled={disabled}
                    style={[
                      styles.segment,
                      selected && styles.segmentSelected,
                    ]}
                    accessibilityRole="button"
                    accessibilityState={{ selected }}
                  >
                    <Text
                      style={[
                        styles.segmentText,
                        selected && styles.segmentTextSelected,
                      ]}
                    >
                      {opt.label}
                    </Text>
                  </Pressable>
                );
              })}
            </View>
          </View>

          <View style={styles.optionBlock}>
            <Text style={styles.optionLabel}>Play as</Text>
            <View style={styles.segmentedControl}>
              {ROLES.map((opt) => {
                const selected = preferredRole === opt.value;
                return (
                  <Pressable
                    key={opt.value}
                    onPress={() => {
                      hapticSelection();
                      setPreferredRole(opt.value);
                    }}
                    disabled={disabled}
                    style={[
                      styles.segment,
                      selected && styles.segmentSelected,
                    ]}
                    accessibilityRole="button"
                    accessibilityState={{ selected }}
                  >
                    <Text
                      style={[
                        styles.segmentText,
                        selected && styles.segmentTextSelected,
                      ]}
                    >
                      {opt.label}
                    </Text>
                  </Pressable>
                );
              })}
            </View>
          </View>

          <Pressable
            onPress={handleStartAi}
            disabled={disabled}
            style={({ pressed }) => [
              styles.aiButton,
              disabled && styles.buttonDisabled,
              pressed && !disabled && styles.buttonPressed,
            ]}
          >
            <Ionicons name="play" size={17} color={colors.inkInverse} />
            <Text style={styles.primaryButtonText}>Start vs Computer</Text>
          </Pressable>
        </View>

        {/* Footer links */}
        <View style={styles.footer}>
          <Pressable
            onPress={() => {
              hapticSelection();
              onOpenRules();
            }}
            style={({ pressed }) => [
              styles.footerPill,
              pressed && styles.buttonPressed,
            ]}
          >
            <Ionicons
              name="book-outline"
              size={15}
              color={colors.inkSecondary}
            />
            <Text style={styles.footerPillText}>How to Play</Text>
          </Pressable>

          <Pressable
            onPress={() => {
              hapticSelection();
              onOpenServerSettings();
            }}
            style={({ pressed }) => [
              styles.footerPill,
              pressed && styles.buttonPressed,
            ]}
          >
            <Ionicons
              name="cloud-outline"
              size={15}
              color={isCustomServer ? colors.brandAccent : colors.inkSecondary}
            />
            <Text
              style={[
                styles.footerPillText,
                isCustomServer && { color: colors.brandAccent },
              ]}
              numberOfLines={1}
            >
              {isCustomServer
                ? serverUrl.replace(/^https?:\/\//, '')
                : 'Railway Prod API'}
            </Text>
          </Pressable>
        </View>
      </ScrollView>
    </KeyboardAvoidingView>
  );
}

const styles = StyleSheet.create({
  flex: {
    flex: 1,
  },
  scrollContent: {
    paddingHorizontal: spacing.lg,
    paddingTop: spacing.sm,
    paddingBottom: spacing.xxl + 12,
    gap: spacing.lg,
  },
  hero: {
    alignItems: 'center',
    gap: 8,
    paddingVertical: spacing.xs,
  },
  emblem: {
    width: 60,
    height: 60,
    borderRadius: 16,
    backgroundColor: colors.surface,
    borderWidth: 1.5,
    borderColor: colors.border,
    padding: 6,
    flexDirection: 'row',
    flexWrap: 'wrap',
    shadowColor: colors.ink,
    shadowOffset: { width: 0, height: 3 },
    shadowOpacity: 0.08,
    shadowRadius: 8,
    elevation: 2,
  },
  emblemCell: {
    width: '33.33%',
    height: '33.33%',
    alignItems: 'center',
    justifyContent: 'center',
  },
  emblemText: {
    fontSize: 12,
    fontWeight: '900',
  },
  title: {
    fontSize: 26,
    fontWeight: '800',
    color: colors.ink,
    letterSpacing: -0.4,
    textAlign: 'center',
  },
  subtitle: {
    fontSize: 14,
    color: colors.inkSecondary,
    textAlign: 'center',
    lineHeight: 20,
    maxWidth: 300,
  },
  offlineBanner: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
    backgroundColor: colors.warningSoft,
    borderColor: colors.warningBorder,
    borderWidth: 1,
    borderRadius: radius.md,
    paddingHorizontal: 12,
    paddingVertical: 8,
    marginTop: 4,
  },
  offlineText: {
    fontSize: 12,
    fontWeight: '600',
    color: '#92400E',
    flexShrink: 1,
  },
  retryChip: {
    backgroundColor: colors.ink,
    borderRadius: radius.pill,
    paddingHorizontal: 10,
    paddingVertical: 4,
  },
  retryChipText: {
    color: colors.inkInverse,
    fontSize: 12,
    fontWeight: '700',
  },
  card: {
    backgroundColor: colors.surface,
    borderRadius: radius.lg,
    borderWidth: 1,
    borderColor: colors.border,
    padding: spacing.lg,
    gap: spacing.md,
    shadowColor: colors.ink,
    shadowOffset: { width: 0, height: 2 },
    shadowOpacity: 0.05,
    shadowRadius: 8,
    elevation: 2,
  },
  cardHeader: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
  },
  cardTitle: {
    fontSize: 17,
    fontWeight: '700',
    color: colors.ink,
  },
  primaryButton: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 8,
    backgroundColor: colors.brand,
    borderRadius: radius.md,
    paddingVertical: 14,
    paddingHorizontal: spacing.lg,
  },
  aiButton: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 8,
    backgroundColor: colors.oPrimary,
    borderRadius: radius.md,
    paddingVertical: 14,
    paddingHorizontal: spacing.lg,
    marginTop: 2,
  },
  primaryButtonText: {
    color: colors.inkInverse,
    fontSize: 15,
    fontWeight: '700',
  },
  dividerRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
  },
  dividerLine: {
    flex: 1,
    height: StyleSheet.hairlineWidth * 2,
    backgroundColor: colors.border,
  },
  dividerText: {
    fontSize: 11,
    fontWeight: '700',
    color: colors.inkMuted,
    letterSpacing: 0.8,
  },
  joinRow: {
    flexDirection: 'row',
    gap: 10,
  },
  codeInput: {
    flex: 1,
    backgroundColor: colors.surfaceSubtle,
    borderColor: colors.borderStrong,
    borderWidth: 1,
    borderRadius: radius.md,
    paddingHorizontal: 14,
    paddingVertical: 12,
    fontSize: 18,
    fontWeight: '800',
    letterSpacing: 3,
    color: colors.ink,
    textAlign: 'center',
  },
  joinButton: {
    backgroundColor: colors.xPrimary,
    borderRadius: radius.md,
    paddingHorizontal: 22,
    justifyContent: 'center',
    alignItems: 'center',
  },
  joinButtonText: {
    color: colors.inkInverse,
    fontSize: 15,
    fontWeight: '700',
  },
  optionBlock: {
    gap: 6,
  },
  optionLabel: {
    fontSize: 12,
    fontWeight: '700',
    color: colors.inkSecondary,
    textTransform: 'uppercase',
    letterSpacing: 0.6,
  },
  segmentedControl: {
    flexDirection: 'row',
    backgroundColor: colors.surfaceMuted,
    borderRadius: radius.md,
    padding: 3,
    gap: 3,
  },
  segment: {
    flex: 1,
    paddingVertical: 9,
    borderRadius: radius.sm + 2,
    alignItems: 'center',
    justifyContent: 'center',
  },
  segmentSelected: {
    backgroundColor: colors.surface,
    shadowColor: colors.ink,
    shadowOffset: { width: 0, height: 1 },
    shadowOpacity: 0.08,
    shadowRadius: 3,
    elevation: 1,
  },
  segmentText: {
    fontSize: 13,
    fontWeight: '600',
    color: colors.inkSecondary,
  },
  segmentTextSelected: {
    color: colors.ink,
    fontWeight: '700',
  },
  buttonDisabled: {
    opacity: 0.45,
  },
  buttonPressed: {
    opacity: 0.78,
  },
  footer: {
    flexDirection: 'row',
    justifyContent: 'center',
    flexWrap: 'wrap',
    gap: 10,
  },
  footerPill: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 6,
    backgroundColor: colors.surface,
    borderColor: colors.border,
    borderWidth: 1,
    borderRadius: radius.pill,
    paddingHorizontal: 13,
    paddingVertical: 8,
    maxWidth: 220,
  },
  footerPillText: {
    fontSize: 12,
    fontWeight: '600',
    color: colors.inkSecondary,
  },
});
