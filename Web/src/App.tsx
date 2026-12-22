import { useState } from 'react';
import RoomManager from './components/RoomManager';
import AppHeader from './components/AppHeader';
import InRoomPanel from './components/InRoomPanel';
import AccountModal from './components/AccountModal';
import { useGameSession } from './hooks/useGameSession';

function App() {
  const session = useGameSession();
  const [accountModalOpen, setAccountModalOpen] = useState(false);

  return (
    <div className="app-container">
      <AppHeader
        isConnected={session.isConnected}
        statusMessage={session.statusMessage}
        currentRoom={session.currentRoom}
        playerRole={session.playerRole}
        gameMode={session.gameMode}
        aiDifficulty={session.aiDifficulty}
        errorMessage={session.errorMessage}
        authUser={session.authUser}
        authError={session.authError}
        onDismissError={session.dismissError}
        onDismissAuthError={session.dismissAuthError}
        onOpenAccountModal={() => setAccountModalOpen(true)}
      />

      {!session.currentRoom ? (
        <RoomManager
          onCreateRoom={session.createRoom}
          onCreateAiRoom={session.createAiRoom}
          onJoinRoom={session.joinRoom}
          disabled={!session.isConnected}
          authUser={session.authUser}
          authBusy={session.authBusy}
          googleConfiguredOnServer={session.googleConfiguredOnServer}
          googleNonce={session.googleNonce}
          accountSummary={session.accountSummary}
          onSignInWithGoogle={session.signInWithGoogle}
          onOpenAccountModal={() => setAccountModalOpen(true)}
        />
      ) : (
        <InRoomPanel
          isConnected={session.isConnected}
          isInGame={session.isInGame}
          gameIsTerminal={session.gameIsTerminal}
          currentRoom={session.currentRoom}
          playerRole={session.playerRole}
          roomPlayers={session.roomPlayers}
          gameMode={session.gameMode}
          gameHistory={session.gameHistory}
          chatMessages={session.chatMessages}
          onResetBoard={session.resetBoard}
          onSetAlmostWon={session.setAlmostWon}
          onLeaveRoom={session.leaveRoom}
          onSendMessage={session.sendMessage}
        />
      )}

      <AccountModal
        isOpen={accountModalOpen}
        onClose={() => setAccountModalOpen(false)}
        authUser={session.authUser}
        authBusy={session.authBusy}
        authError={session.authError}
        googleConfiguredOnServer={session.googleConfiguredOnServer}
        googleNonce={session.googleNonce}
        isConnected={session.isConnected}
        inRoom={Boolean(session.currentRoom)}
        accountSummary={session.accountSummary}
        accountSummaryLoading={session.accountSummaryLoading}
        onSignInWithGoogle={session.signInWithGoogle}
        onSignOut={session.signOut}
        onUpdateDisplayName={session.updateDisplayName}
        onFetchAccountSummary={session.fetchAccountSummary}
        onDismissAuthError={session.dismissAuthError}
      />
    </div>
  );
}

export default App;
