import { BoardState, SquareValue } from '../types';
import Board from './Board';
import { LastMove } from './gameUtils';

interface GameBoardProps {
  current: BoardState;
  xIsNext: boolean;
  onBoardGameClick: (i: number, j: number) => void;
  canMakeMove: boolean;
  lastOpponentMove?: LastMove | null;
}

// This component manages displaying the full game board and handles moves being made
function GameBoard({ current, onBoardGameClick, canMakeMove, lastOpponentMove }: GameBoardProps) {
    
    const renderBoard = (curr: BoardState, j: number) => {
        // Set flag if board is available to be played on
        let boardActive = false;
        // Board is active if it's the available board and player can make moves
        if (canMakeMove && (curr.availableBoard === j || curr.availableBoard === 4)) {
            // Also check if board is not already won or tied
            if (!curr.bigSquares[j]) {
                boardActive = true;
            }
        }

        let displaySquares: SquareValue[];
        // If board is won, then display all squares as winning player
        if (curr.bigSquares[j]) 
            displaySquares = Array(9).fill(curr.bigSquares[j]) as SquareValue[]
        else 
            displaySquares = curr.squares[j]

        const lastOpponentMoveSquare =
            lastOpponentMove && lastOpponentMove.boardIndex === j
                ? lastOpponentMove.squareIndex
                : null;

        return (
            <Board
                key={j}
                squares={displaySquares}
                onClick={(i) => onBoardGameClick(i, j)}
                active={boardActive}
                disabled={!canMakeMove}
                lastOpponentMoveSquare={lastOpponentMoveSquare}
            />
        );
    };

    return (
        <div className="game-board">
            <div className="grid">
            {Array.from({ length: 9 }, (_, j) => renderBoard(current, j))}
            </div> 
        </div>
    );
}

export default GameBoard;

