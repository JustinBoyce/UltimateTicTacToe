import React from 'react';
import { Pressable, StyleSheet, Text, View } from 'react-native';
import type { SquareValue } from '../types';
import { colors } from '../theme/tokens';
import { hapticMove } from '../utils/haptics';

interface SubBoardProps {
  boardIndex: number;
  squares: SquareValue[];
  owner: SquareValue;
  isActive: boolean;
  isOpponentTarget: boolean;
  isWinningMacroCell: boolean;
  activeTurnRole: 'X' | 'O';
  disabled: boolean;
  lastOpponentMoveSquare: number | null;
  subBoardSize: number;
  onPressSquare: (squareIndex: number) => void;
}

export const SubBoard = React.memo(function SubBoard({
  boardIndex,
  squares,
  owner,
  isActive,
  isOpponentTarget,
  isWinningMacroCell,
  activeTurnRole,
  disabled,
  lastOpponentMoveSquare,
  subBoardSize,
  onPressSquare,
}: SubBoardProps) {
  const isClosed = owner !== null && owner !== undefined;
  const activeAccent =
    activeTurnRole === 'X' ? colors.xPrimary : colors.oPrimary;
  const activeBg = activeTurnRole === 'X' ? '#FFF8F9' : '#F6FAFF';

  let borderColor: string = colors.borderStrong;
  let borderWidth = 1.5;
  let backgroundColor: string = colors.surface;

  if (isWinningMacroCell) {
    borderColor = colors.winLineBorder;
    borderWidth = 2.5;
    backgroundColor =
      owner === 'X'
        ? colors.xSoft
        : owner === 'O'
          ? colors.oSoft
          : colors.winLineGlow;
  } else if (isClosed) {
    borderColor =
      owner === 'X'
        ? colors.xBorder
        : owner === 'O'
          ? colors.oBorder
          : colors.borderStrong;
    borderWidth = 1.5;
    backgroundColor =
      owner === 'X'
        ? colors.xSoft
        : owner === 'O'
          ? colors.oSoft
          : colors.tieSoft;
  } else if (isActive) {
    borderColor = activeAccent;
    borderWidth = 2.5;
    backgroundColor = activeBg;
  } else if (isOpponentTarget) {
    borderColor = colors.inkMuted;
    borderWidth = 2;
    backgroundColor = colors.surface;
  } else {
    backgroundColor = colors.surfaceSubtle;
  }

  const innerSize = Math.max(0, subBoardSize - borderWidth * 2);
  const cellFontSize = Math.max(13, Math.floor(innerSize / 4.4));
  const macroFontSize = Math.max(36, Math.floor(innerSize * 0.56));

  const renderCell = (i: number) => {
    const val = squares[i];
    const isEmpty = !val;
    const canTap = isActive && isEmpty && !disabled && !isClosed;
    const isLastOpp = lastOpponentMoveSquare === i;

    const row = Math.floor(i / 3);
    const col = i % 3;

    return (
      <Pressable
        key={i}
        onPress={() => {
          if (!canTap) return;
          hapticMove();
          onPressSquare(i);
        }}
        disabled={!canTap}
        accessibilityRole="button"
        accessibilityLabel={`Board ${boardIndex + 1}, cell ${i + 1}${
          val ? `, ${val}` : ', empty'
        }${isLastOpp ? ', last opponent move' : ''}`}
        accessibilityState={{ disabled: !canTap }}
        style={({ pressed }) => [
          styles.cell,
          col < 2 && styles.cellRightBorder,
          row < 2 && styles.cellBottomBorder,
          isLastOpp && styles.lastMoveCell,
          pressed && canTap && styles.cellPressed,
        ]}
      >
        {val ? (
          <Text
            style={[
              styles.cellText,
              {
                fontSize: cellFontSize,
                color:
                  val === 'X'
                    ? colors.xPrimary
                    : val === 'O'
                      ? colors.oPrimary
                      : colors.tiePrimary,
              },
            ]}
          >
            {val}
          </Text>
        ) : null}
        {isLastOpp && !isClosed ? <View style={styles.lastMoveDot} /> : null}
      </Pressable>
    );
  };

  return (
    <View
      style={[
        styles.container,
        {
          width: subBoardSize,
          height: subBoardSize,
          borderColor,
          borderWidth,
          backgroundColor,
          opacity: !isActive && !isClosed && !isOpponentTarget && !isWinningMacroCell ? 0.68 : 1,
        },
        isActive && styles.activeShadow,
      ]}
    >
      <View
        style={[
          styles.grid,
          isClosed && styles.closedUnderlyingGrid,
        ]}
      >
        {[0, 1, 2].map((row) => (
          <View key={row} style={styles.row}>
            {renderCell(row * 3)}
            {renderCell(row * 3 + 1)}
            {renderCell(row * 3 + 2)}
          </View>
        ))}
      </View>

      {isClosed ? (
        <View pointerEvents="none" style={styles.ownerOverlay}>
          {owner === '/' ? (
            <View style={styles.tieBadge}>
              <Text style={styles.tieBadgeText}>TIE</Text>
            </View>
          ) : (
            <Text
              style={[
                styles.ownerMark,
                {
                  fontSize: macroFontSize,
                  color: owner === 'X' ? colors.xPrimary : colors.oPrimary,
                },
              ]}
            >
              {owner}
            </Text>
          )}
        </View>
      ) : null}
    </View>
  );
});

const styles = StyleSheet.create({
  container: {
    borderRadius: 10,
    overflow: 'hidden',
    position: 'relative',
  },
  activeShadow: {
    shadowColor: colors.ink,
    shadowOffset: { width: 0, height: 2 },
    shadowOpacity: 0.12,
    shadowRadius: 4,
    elevation: 3,
  },
  grid: {
    flex: 1,
  },
  closedUnderlyingGrid: {
    opacity: 0.16,
  },
  row: {
    flex: 1,
    flexDirection: 'row',
  },
  cell: {
    flex: 1,
    alignItems: 'center',
    justifyContent: 'center',
    position: 'relative',
  },
  cellRightBorder: {
    borderRightWidth: StyleSheet.hairlineWidth * 2,
    borderRightColor: colors.gridDivider,
  },
  cellBottomBorder: {
    borderBottomWidth: StyleSheet.hairlineWidth * 2,
    borderBottomColor: colors.gridDivider,
  },
  cellPressed: {
    backgroundColor: 'rgba(15, 23, 42, 0.07)',
  },
  cellText: {
    fontWeight: '800',
    includeFontPadding: false,
  },
  lastMoveCell: {
    backgroundColor: colors.lastMoveBg,
  },
  lastMoveDot: {
    position: 'absolute',
    top: 3,
    right: 3,
    width: 6,
    height: 6,
    borderRadius: 3,
    backgroundColor: colors.lastMoveDot,
  },
  ownerOverlay: {
    position: 'absolute',
    top: 0,
    right: 0,
    bottom: 0,
    left: 0,
    alignItems: 'center',
    justifyContent: 'center',
  },
  ownerMark: {
    fontWeight: '900',
    includeFontPadding: false,
  },
  tieBadge: {
    backgroundColor: 'rgba(100, 116, 139, 0.16)',
    borderColor: 'rgba(100, 116, 139, 0.35)',
    borderWidth: 1,
    borderRadius: 8,
    paddingHorizontal: 10,
    paddingVertical: 4,
  },
  tieBadgeText: {
    color: colors.tiePrimary,
    fontSize: 13,
    fontWeight: '800',
    letterSpacing: 1.5,
  },
});
