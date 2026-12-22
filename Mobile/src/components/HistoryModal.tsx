import React from 'react';
import {
  FlatList,
  Modal,
  Pressable,
  StyleSheet,
  Text,
  View,
} from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import type { BoardState } from '../types';
import { formatMoveSummary, getMoveDiffAtStep } from '../game/gameUtils';
import { colors, radius, spacing } from '../theme/tokens';

interface HistoryModalProps {
  visible: boolean;
  history: BoardState[];
  currentStep: number;
  onSelectStep: (step: number) => void;
  onClose: () => void;
}

export function HistoryModal({
  visible,
  history,
  currentStep,
  onSelectStep,
  onClose,
}: HistoryModalProps) {
  const latestStep = Math.max(0, history.length - 1);
  const steps = history.map((_, idx) => idx);

  return (
    <Modal
      visible={visible}
      animationType="slide"
      presentationStyle="pageSheet"
      onRequestClose={onClose}
    >
      <SafeAreaView style={styles.safeArea} edges={['top', 'bottom']}>
        <View style={styles.header}>
          <Text style={styles.headerTitle}>Move History</Text>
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

        <FlatList
          data={steps}
          keyExtractor={(step) => String(step)}
          contentContainerStyle={styles.listContent}
          renderItem={({ item: step }) => {
            const diff = getMoveDiffAtStep(history, step);
            const summary = formatMoveSummary(diff, step);
            const isSelected = step === currentStep;
            const isLive = step === latestStep;

            return (
              <Pressable
                onPress={() => onSelectStep(step)}
                style={({ pressed }) => [
                  styles.row,
                  isSelected && styles.rowSelected,
                  pressed && styles.pressed,
                ]}
              >
                <View style={styles.stepIndex}>
                  <Text style={styles.stepIndexText}>#{step}</Text>
                </View>

                <Text
                  style={[
                    styles.summaryText,
                    isSelected && styles.summaryTextSelected,
                  ]}
                >
                  {summary}
                </Text>

                {isLive ? (
                  <View style={styles.liveBadge}>
                    <Text style={styles.liveBadgeText}>LIVE</Text>
                  </View>
                ) : null}
              </Pressable>
            );
          }}
        />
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
  listContent: {
    padding: spacing.lg,
    gap: 8,
  },
  row: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
    backgroundColor: colors.surface,
    borderColor: colors.border,
    borderWidth: 1,
    borderRadius: radius.md,
    paddingHorizontal: 14,
    paddingVertical: 13,
  },
  rowSelected: {
    borderColor: colors.oPrimary,
    backgroundColor: colors.oSoft,
  },
  stepIndex: {
    minWidth: 34,
    paddingHorizontal: 7,
    paddingVertical: 3,
    borderRadius: 6,
    backgroundColor: colors.surfaceMuted,
    alignItems: 'center',
  },
  stepIndexText: {
    fontSize: 12,
    fontWeight: '800',
    color: colors.inkSecondary,
  },
  summaryText: {
    flex: 1,
    fontSize: 14,
    fontWeight: '600',
    color: colors.ink,
  },
  summaryTextSelected: {
    fontWeight: '800',
  },
  liveBadge: {
    backgroundColor: colors.successSoft,
    borderColor: '#A7F3D0',
    borderWidth: 1,
    borderRadius: radius.pill,
    paddingHorizontal: 8,
    paddingVertical: 3,
  },
  liveBadgeText: {
    fontSize: 10,
    fontWeight: '800',
    color: colors.success,
    letterSpacing: 0.6,
  },
  pressed: {
    opacity: 0.72,
  },
});
