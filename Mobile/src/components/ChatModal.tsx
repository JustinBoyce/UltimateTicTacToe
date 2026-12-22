import React, { useRef, useState } from 'react';
import {
  FlatList,
  KeyboardAvoidingView,
  Modal,
  Platform,
  Pressable,
  StyleSheet,
  Text,
  TextInput,
  View,
} from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { Ionicons } from '@expo/vector-icons';
import type { ChatEntry } from '../types';
import { colors, radius, spacing } from '../theme/tokens';
import { hapticTap } from '../utils/haptics';

interface ChatModalProps {
  visible: boolean;
  messages: ChatEntry[];
  disabled?: boolean;
  onSend: (text: string) => void;
  onClose: () => void;
}

const MAX_CHAT_MESSAGE_LENGTH = 500;

export function ChatModal({
  visible,
  messages,
  disabled,
  onSend,
  onClose,
}: ChatModalProps) {
  const [draft, setDraft] = useState('');
  const listRef = useRef<FlatList<ChatEntry>>(null);

  const handleSend = () => {
    const trimmed = draft.trim().slice(0, MAX_CHAT_MESSAGE_LENGTH);
    if (!trimmed || disabled) return;
    hapticTap();
    onSend(trimmed);
    setDraft('');
  };

  return (
    <Modal
      visible={visible}
      animationType="slide"
      presentationStyle="pageSheet"
      onRequestClose={onClose}
    >
      <SafeAreaView style={styles.safeArea} edges={['top', 'bottom']}>
        <View style={styles.header}>
          <Text style={styles.headerTitle}>Room Chat</Text>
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

        <KeyboardAvoidingView
          style={styles.flex}
          behavior={Platform.OS === 'ios' ? 'padding' : undefined}
          keyboardVerticalOffset={Platform.OS === 'ios' ? 48 : 0}
        >
          <FlatList
            ref={listRef}
            data={messages}
            keyExtractor={(item) => item.id}
            contentContainerStyle={
              messages.length === 0
                ? styles.emptyContainer
                : styles.messagesList
            }
            onContentSizeChange={() =>
              listRef.current?.scrollToEnd({ animated: true })
            }
            ListEmptyComponent={
              <View style={styles.emptyState}>
                <Ionicons
                  name="chatbubbles-outline"
                  size={36}
                  color={colors.inkMuted}
                />
                <Text style={styles.emptyTitle}>No messages yet</Text>
                <Text style={styles.emptySubtext}>
                  Say hi to your opponent while you play.
                </Text>
              </View>
            }
            renderItem={({ item }) => {
              const isMe = item.sender === 'me';
              return (
                <View
                  style={[
                    styles.bubbleRow,
                    isMe ? styles.bubbleRowMe : styles.bubbleRowOpponent,
                  ]}
                >
                  <View
                    style={[
                      styles.bubble,
                      isMe ? styles.bubbleMe : styles.bubbleOpponent,
                    ]}
                  >
                    <Text
                      style={[
                        styles.bubbleText,
                        isMe ? styles.bubbleTextMe : styles.bubbleTextOpponent,
                      ]}
                    >
                      {item.text}
                    </Text>
                  </View>
                </View>
              );
            }}
          />

          <View style={styles.composer}>
            <TextInput
              value={draft}
              onChangeText={setDraft}
              placeholder={disabled ? 'Disconnected...' : 'Type a message...'}
              placeholderTextColor={colors.inkMuted}
              editable={!disabled}
              maxLength={MAX_CHAT_MESSAGE_LENGTH}
              returnKeyType="send"
              onSubmitEditing={handleSend}
              style={styles.input}
            />
            <Pressable
              onPress={handleSend}
              disabled={disabled || !draft.trim()}
              style={({ pressed }) => [
                styles.sendBtn,
                (disabled || !draft.trim()) && styles.sendBtnDisabled,
                pressed && styles.pressed,
              ]}
              accessibilityLabel="Send message"
            >
              <Ionicons name="arrow-up" size={19} color={colors.inkInverse} />
            </Pressable>
          </View>
        </KeyboardAvoidingView>
      </SafeAreaView>
    </Modal>
  );
}

const styles = StyleSheet.create({
  safeArea: {
    flex: 1,
    backgroundColor: colors.background,
  },
  flex: {
    flex: 1,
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
  messagesList: {
    padding: spacing.lg,
    gap: 10,
  },
  emptyContainer: {
    flex: 1,
    justifyContent: 'center',
    alignItems: 'center',
    padding: spacing.xl,
  },
  emptyState: {
    alignItems: 'center',
    gap: 8,
  },
  emptyTitle: {
    fontSize: 16,
    fontWeight: '700',
    color: colors.ink,
  },
  emptySubtext: {
    fontSize: 13,
    color: colors.inkSecondary,
    textAlign: 'center',
  },
  bubbleRow: {
    flexDirection: 'row',
  },
  bubbleRowMe: {
    justifyContent: 'flex-end',
  },
  bubbleRowOpponent: {
    justifyContent: 'flex-start',
  },
  bubble: {
    maxWidth: '78%',
    borderRadius: 18,
    paddingHorizontal: 14,
    paddingVertical: 10,
  },
  bubbleMe: {
    backgroundColor: colors.oPrimary,
    borderBottomRightRadius: 4,
  },
  bubbleOpponent: {
    backgroundColor: colors.surface,
    borderColor: colors.border,
    borderWidth: 1,
    borderBottomLeftRadius: 4,
  },
  bubbleText: {
    fontSize: 15,
    lineHeight: 20,
  },
  bubbleTextMe: {
    color: colors.inkInverse,
  },
  bubbleTextOpponent: {
    color: colors.ink,
  },
  composer: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
    paddingHorizontal: spacing.md,
    paddingVertical: 10,
    backgroundColor: colors.surface,
    borderTopWidth: 1,
    borderTopColor: colors.border,
  },
  input: {
    flex: 1,
    backgroundColor: colors.surfaceSubtle,
    borderColor: colors.borderStrong,
    borderWidth: 1,
    borderRadius: radius.pill,
    paddingHorizontal: 16,
    paddingVertical: 10,
    fontSize: 15,
    color: colors.ink,
  },
  sendBtn: {
    width: 38,
    height: 38,
    borderRadius: 19,
    backgroundColor: colors.oPrimary,
    alignItems: 'center',
    justifyContent: 'center',
  },
  sendBtnDisabled: {
    opacity: 0.4,
  },
  pressed: {
    opacity: 0.7,
  },
});
