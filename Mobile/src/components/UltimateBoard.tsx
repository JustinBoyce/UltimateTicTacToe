import React from 'react';
import { StyleSheet, useWindowDimensions, View } from 'react-native';
import type { BoardState } from '../types';
import type { MoveDiff } from '../game/gameUtils';
import { colors, radius } from '../theme/tokens';
import { SubBoard } from './SubBoard';

interface UltimateBoardProps {
  board: BoardState;
  canMakeMove: boolean;
  lastOpponentMove: MoveDiff | null;
  winningLine: readonly [number, number, number] | null;
  onPressCell: (squareIndex: number, boardIndex: number) => void;
}

const OUTER_PADDING = 8;
const GRID_GAP = 7;

export function UltimateBoard({
  board,
  canMakeMove,
  lastOpponentMove,
  winningLine,
  onPressCell,
}: UltimateBoardProps) {
  const { width, height } = useWindowDimensions();

  // Keep the full 9x9 board crisp and comfortable without forcing vertical scroll on iPhone
  const maxByWidth = width - 24;
  const maxByHeight = height * 0.54;
  const boardSize = Math.max(
    264,
    Math.floor(Math.min(maxByWidth, maxByHeight, 460))
  );
  const subBoardSize = Math.floor(
    (boardSize - OUTER_PADDING * 2 - GRID_GAP * 2) / 3
  );
  const exactContainerSize = subBoardSize * 3 + OUTER_PADDING * 2 + GRID_GAP * 2;

  const activeTurnRole: 'X' | 'O' = board.xIsNext ? 'X' : 'O';
  const isTerminal = winningLine !== null;

  const renderSubBoard = (j: number) => {
    const owner = board.bigSquares[j];
    const isClosed = owner !== null && owner !== undefined;
    const isTargetedBoard =
      board.availableBoard === j || board.availableBoard === 4;

    const isActive = canMakeMove && !isClosed && isTargetedBoard;
    const isOpponentTarget =
      !canMakeMove && !isTerminal && !isClosed && isTargetedBoard;
    const isWinningMacroCell =
      winningLine !== null && winningLine.includes(j);

    const lastOpponentMoveSquare =
      lastOpponentMove && lastOpponentMove.boardIndex === j
        ? lastOpponentMove.squareIndex
        : null;

    return (
      <SubBoard
        key={j}
        boardIndex={j}
        squares={board.squares[j]}
        owner={owner}
        isActive={isActive}
        isOpponentTarget={isOpponentTarget}
        isWinningMacroCell={isWinningMacroCell}
        activeTurnRole={activeTurnRole}
        disabled={!canMakeMove}
        lastOpponentMoveSquare={lastOpponentMoveSquare}
        subBoardSize={subBoardSize}
        onPressSquare={(i) => onPressCell(i, j)}
      />
    );
  };

  return (
    <View
      style={[
        styles.boardFrame,
        {
          width: exactContainerSize,
          height: exactContainerSize,
          padding: OUTER_PADDING,
          gap: GRID_GAP,
        },
      ]}
    >
      {[0, 1, 2].map((row) => (
        <View key={row} style={[styles.boardRow, { gap: GRID_GAP }]}>
          {renderSubBoard(row * 3)}
          {renderSubBoard(row * 3 + 1)}
          {renderSubBoard(row * 3 + 2)}
        </View>
      ))}
    </View>
  );
}

const styles = StyleSheet.create({
  boardFrame: {
    backgroundColor: colors.boardFrame,
    borderRadius: radius.lg,
    alignSelf: 'center',
    shadowColor: colors.ink,
    shadowOffset: { width: 0, height: 6 },
    shadowOpacity: 0.14,
    shadowRadius: 14,
    elevation: 6,
  },
  boardRow: {
    flexDirection: 'row',
  },
});
