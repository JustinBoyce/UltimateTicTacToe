import React, { useState } from 'react';
import { StyleSheet } from 'react-native';
import { StatusBar } from 'expo-status-bar';
import { SafeAreaProvider, SafeAreaView } from 'react-native-safe-area-context';
import { useGameSession } from './src/hooks/useGameSession';
import { AppHeader } from './src/components/AppHeader';
import { LobbyScreen } from './src/components/LobbyScreen';
import { GameScreen } from './src/components/GameScreen';
import { RulesModal } from './src/components/RulesModal';
import { ServerSettingsModal } from './src/components/ServerSettingsModal';
import { colors } from './src/theme/tokens';

function AppShell() {
  const session = useGameSession();
  const [rulesOpen, setRulesOpen] = useState(false);
  const [serverSettingsOpen, setServerSettingsOpen] = useState(false);

  return (
    <SafeAreaView style={styles.safeArea} edges={['top', 'bottom']}>
      <StatusBar style="dark" />

      <AppHeader
        isConnected={session.isConnected}
        isConnecting={session.isConnecting}
        isCustomServer={session.isCustomServer}
        currentRoom={session.currentRoom}
        playerRole={session.playerRole}
        gameMode={session.gameMode}
        aiDifficulty={session.aiDifficulty}
        errorMessage={session.errorMessage}
        onDismissError={session.dismissError}
        onOpenRules={() => setRulesOpen(true)}
        onOpenServerSettings={() => setServerSettingsOpen(true)}
      />

      {!session.currentRoom ? (
        <LobbyScreen
          isConnected={session.isConnected}
          statusMessage={session.statusMessage}
          serverUrl={session.serverUrl}
          isCustomServer={session.isCustomServer}
          onCreateRoom={() => session.createRoom()}
          onCreateAiRoom={session.createAiRoom}
          onJoinRoom={session.joinRoom}
          onOpenRules={() => setRulesOpen(true)}
          onOpenServerSettings={() => setServerSettingsOpen(true)}
          onReconnect={session.reconnectSocket}
        />
      ) : (
        <GameScreen
          isConnected={session.isConnected}
          currentRoom={session.currentRoom}
          playerRole={session.playerRole}
          roomStatus={session.roomStatus}
          gameMode={session.gameMode}
          gameHistory={session.gameHistory}
          chatMessages={session.chatMessages}
          unreadChatCount={session.unreadChatCount}
          onMakeMove={session.makeMove}
          onResetBoard={session.resetBoard}
          onLeaveRoom={session.leaveRoom}
          onSendMessage={session.sendMessage}
          onChatOpenChange={session.setChatOpenState}
        />
      )}

      <RulesModal visible={rulesOpen} onClose={() => setRulesOpen(false)} />

      <ServerSettingsModal
        visible={serverSettingsOpen}
        serverUrl={session.serverUrl}
        isCustomServer={session.isCustomServer}
        isConnected={session.isConnected}
        statusMessage={session.statusMessage}
        onSaveServerUrl={session.updateServerUrl}
        onClose={() => setServerSettingsOpen(false)}
      />
    </SafeAreaView>
  );
}

export default function App() {
  return (
    <SafeAreaProvider>
      <AppShell />
    </SafeAreaProvider>
  );
}

const styles = StyleSheet.create({
  safeArea: {
    flex: 1,
    backgroundColor: colors.background,
  },
});
