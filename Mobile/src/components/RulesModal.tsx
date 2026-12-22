import React from 'react';
import {
  Modal,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  View,
} from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { Ionicons } from '@expo/vector-icons';
import { colors, radius, spacing } from '../theme/tokens';

interface RulesModalProps {
  visible: boolean;
  onClose: () => void;
}

const RULE_ITEMS = [
  {
    icon: 'grid-outline' as const,
    color: colors.xPrimary,
    title: 'Win 3 Mini-Boards in a Row',
    body: 'The big 3×3 board contains nine classic Tic Tac Toe boards. Claim three mini-boards in a line—horizontally, vertically, or diagonally—to win the match.',
  },
  {
    icon: 'navigate-outline' as const,
    color: colors.oPrimary,
    title: 'Your Square Sends Your Opponent',
    body: 'The square you pick inside a mini-board determines which mini-board your opponent must play in next. For example, playing the top-right square sends them to the top-right mini-board.',
  },
  {
    icon: 'sparkles-outline' as const,
    color: colors.success,
    title: 'Free Moves (Play Anywhere)',
    body: 'Playable mini-boards light up in your color. When a center square is played, a mini-board is won, or your opponent is sent to an already-finished mini-board, they can play in any open mini-board.',
  },
  {
    icon: 'swap-horizontal-outline' as const,
    color: colors.warning,
    title: 'Tied Mini-Boards Are Wildcards',
    body: 'If a mini-board fills up without a winner, it is marked TIE and counts for BOTH X and O when forming a winning line on the big board.',
  },
];

export function RulesModal({ visible, onClose }: RulesModalProps) {
  return (
    <Modal
      visible={visible}
      animationType="slide"
      presentationStyle="pageSheet"
      onRequestClose={onClose}
    >
      <SafeAreaView style={styles.safeArea} edges={['top', 'bottom']}>
        <View style={styles.header}>
          <Text style={styles.headerTitle}>How to Play</Text>
          <Pressable
            onPress={onClose}
            style={({ pressed }) => [
              styles.doneBtn,
              pressed && styles.pressed,
            ]}
          >
            <Text style={styles.doneBtnText}>Done</Text>
          </Pressable>
        </View>

        <ScrollView
          contentContainerStyle={styles.content}
          showsVerticalScrollIndicator={false}
        >
          {RULE_ITEMS.map((item) => (
            <View key={item.title} style={styles.ruleCard}>
              <View
                style={[
                  styles.iconCircle,
                  { backgroundColor: `${item.color}18` },
                ]}
              >
                <Ionicons name={item.icon} size={20} color={item.color} />
              </View>
              <View style={styles.ruleText}>
                <Text style={styles.ruleTitle}>{item.title}</Text>
                <Text style={styles.ruleBody}>{item.body}</Text>
              </View>
            </View>
          ))}

          <View style={styles.legendCard}>
            <Text style={styles.legendHeading}>Board Cues</Text>
            <View style={styles.legendRow}>
              <View
                style={[
                  styles.legendSwatch,
                  { borderColor: colors.xPrimary, borderWidth: 2 },
                ]}
              />
              <Text style={styles.legendText}>
                Highlighted border — legal mini-board for your turn
              </Text>
            </View>
            <View style={styles.legendRow}>
              <View
                style={[
                  styles.legendSwatch,
                  {
                    backgroundColor: colors.lastMoveBg,
                    borderColor: colors.lastMoveBorder,
                    borderWidth: 1.5,
                  },
                ]}
              />
              <Text style={styles.legendText}>
                Amber square with dot — opponent&apos;s most recent move
              </Text>
            </View>
            <View style={styles.legendRow}>
              <View
                style={[
                  styles.legendSwatch,
                  {
                    borderColor: colors.winLineBorder,
                    borderWidth: 2,
                    backgroundColor: colors.winLineGlow,
                  },
                ]}
              />
              <Text style={styles.legendText}>
                Gold highlight — winning 3-in-a-row line on the big board
              </Text>
            </View>
          </View>
        </ScrollView>
      </SafeAreaView>
    </Modal>
  );
}

const styles = StyleSheet.create({
  safeArea: {
    flex: 1,
    backgroundColor: colors.background,
  },
  header: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingHorizontal: spacing.lg,
    paddingVertical: 14,
    backgroundColor: colors.surface,
    borderBottomWidth: 1,
    borderBottomColor: colors.border,
  },
  headerTitle: {
    fontSize: 18,
    fontWeight: '800',
    color: colors.ink,
  },
  doneBtn: {
    paddingHorizontal: 8,
    paddingVertical: 4,
  },
  doneBtnText: {
    fontSize: 16,
    fontWeight: '700',
    color: colors.oPrimary,
  },
  content: {
    padding: spacing.lg,
    gap: 12,
  },
  ruleCard: {
    flexDirection: 'row',
    gap: 12,
    backgroundColor: colors.surface,
    borderColor: colors.border,
    borderWidth: 1,
    borderRadius: radius.lg,
    padding: spacing.md,
  },
  iconCircle: {
    width: 38,
    height: 38,
    borderRadius: 19,
    alignItems: 'center',
    justifyContent: 'center',
    marginTop: 2,
  },
  ruleText: {
    flex: 1,
    gap: 4,
  },
  ruleTitle: {
    fontSize: 15,
    fontWeight: '800',
    color: colors.ink,
  },
  ruleBody: {
    fontSize: 13.5,
    color: colors.inkSecondary,
    lineHeight: 20,
  },
  legendCard: {
    backgroundColor: colors.surface,
    borderColor: colors.border,
    borderWidth: 1,
    borderRadius: radius.lg,
    padding: spacing.md,
    gap: 10,
    marginTop: 4,
  },
  legendHeading: {
    fontSize: 14,
    fontWeight: '800',
    color: colors.ink,
  },
  legendRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
  },
  legendSwatch: {
    width: 18,
    height: 18,
    borderRadius: 5,
    backgroundColor: colors.surface,
  },
  legendText: {
    flex: 1,
    fontSize: 13,
    color: colors.inkSecondary,
    lineHeight: 18,
  },
  pressed: {
    opacity: 0.7,
  },
});
