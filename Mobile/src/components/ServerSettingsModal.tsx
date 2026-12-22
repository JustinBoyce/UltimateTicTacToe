import React, { useEffect, useState } from 'react';
import {
  KeyboardAvoidingView,
  Modal,
  Platform,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  View,
} from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { Ionicons } from '@expo/vector-icons';
import {
  getDefaultSocketUrl,
  isValidServerUrl,
  normalizeServerUrl,
} from '../config/serverConfig';
import { colors, radius, spacing } from '../theme/tokens';
import { hapticSelection, hapticTap } from '../utils/haptics';

interface ServerSettingsModalProps {
  visible: boolean;
  serverUrl: string;
  isCustomServer: boolean;
  isConnected: boolean;
  statusMessage: string;
  onSaveServerUrl: (customUrl: string | null) => Promise<void>;
  onClose: () => void;
}

export function ServerSettingsModal({
  visible,
  serverUrl,
  isCustomServer,
  isConnected,
  statusMessage,
  onSaveServerUrl,
  onClose,
}: ServerSettingsModalProps) {
  const defaultUrl = getDefaultSocketUrl();
  const [mode, setMode] = useState<'default' | 'custom'>(
    isCustomServer ? 'custom' : 'default'
  );
  const [customInput, setCustomInput] = useState<string>(
    isCustomServer ? serverUrl : 'http://192.168.1.100:8085'
  );
  const [validationError, setValidationError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    if (visible) {
      setMode(isCustomServer ? 'custom' : 'default');
      if (isCustomServer) {
        setCustomInput(serverUrl);
      }
      setValidationError(null);
    }
  }, [visible, isCustomServer, serverUrl]);

  const handleSave = async () => {
    if (mode === 'default') {
      hapticTap();
      setSaving(true);
      await onSaveServerUrl(null);
      setSaving(false);
      onClose();
      return;
    }

    const normalized = normalizeServerUrl(customInput);
    if (!isValidServerUrl(normalized)) {
      setValidationError(
        'Enter a valid http:// or https:// URL (for example http://192.168.1.50:8085).'
      );
      return;
    }

    hapticTap();
    setValidationError(null);
    setSaving(true);
    await onSaveServerUrl(normalized);
    setSaving(false);
    onClose();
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
          <Text style={styles.headerTitle}>Server Settings</Text>
          <Pressable
            onPress={onClose}
            style={({ pressed }) => [
              styles.doneBtn,
              pressed && styles.pressed,
            ]}
          >
            <Text style={styles.doneBtnText}>Close</Text>
          </Pressable>
        </View>

        <KeyboardAvoidingView
          style={styles.flex}
          behavior={Platform.OS === 'ios' ? 'padding' : undefined}
        >
          <ScrollView
            contentContainerStyle={styles.content}
            keyboardShouldPersistTaps="handled"
          >
            <View style={styles.statusCard}>
              <View style={styles.statusRow}>
                <View
                  style={[
                    styles.dot,
                    {
                      backgroundColor: isConnected
                        ? colors.success
                        : colors.warning,
                    },
                  ]}
                />
                <Text style={styles.statusTitle}>{statusMessage}</Text>
              </View>
              <Text style={styles.statusUrl} numberOfLines={2}>
                Active: {serverUrl}
              </Text>
            </View>

            {/* Production Option */}
            <Pressable
              onPress={() => {
                hapticSelection();
                setMode('default');
                setValidationError(null);
              }}
              style={[
                styles.optionCard,
                mode === 'default' && styles.optionCardSelected,
              ]}
            >
              <View style={styles.optionHeader}>
                <Ionicons
                  name={
                    mode === 'default'
                      ? 'radio-button-on'
                      : 'radio-button-off'
                  }
                  size={20}
                  color={
                    mode === 'default' ? colors.oPrimary : colors.inkMuted
                  }
                />
                <Text style={styles.optionTitle}>
                  Production API (Railway)
                </Text>
              </View>
              <Text style={styles.optionDesc}>{defaultUrl}</Text>
              <Text style={styles.optionHint}>
                Recommended for iPhone testing over Wi-Fi or cellular and
                playing with friends anywhere.
              </Text>
            </Pressable>

            {/* Local LAN Option */}
            <Pressable
              onPress={() => {
                hapticSelection();
                setMode('custom');
              }}
              style={[
                styles.optionCard,
                mode === 'custom' && styles.optionCardSelected,
              ]}
            >
              <View style={styles.optionHeader}>
                <Ionicons
                  name={
                    mode === 'custom'
                      ? 'radio-button-on'
                      : 'radio-button-off'
                  }
                  size={20}
                  color={
                    mode === 'custom' ? colors.oPrimary : colors.inkMuted
                  }
                />
                <Text style={styles.optionTitle}>Custom / Local LAN API</Text>
              </View>

              <TextInput
                value={customInput}
                onChangeText={(text) => {
                  setMode('custom');
                  setCustomInput(text);
                  setValidationError(null);
                }}
                placeholder="http://192.168.1.50:8085"
                placeholderTextColor={colors.inkMuted}
                autoCapitalize="none"
                autoCorrect={false}
                keyboardType="url"
                style={styles.urlInput}
              />

              {validationError ? (
                <Text style={styles.errorText}>{validationError}</Text>
              ) : null}

              <Text style={styles.optionHint}>
                When testing against your PC over local Wi-Fi, run the backend
                with SOCKET_SERVER_HOST=0.0.0.0 and enter your PC&apos;s LAN IP
                address above.
              </Text>
            </Pressable>

            <Pressable
              onPress={handleSave}
              disabled={saving}
              style={({ pressed }) => [
                styles.saveBtn,
                saving && styles.disabled,
                pressed && styles.pressed,
              ]}
            >
              <Text style={styles.saveBtnText}>
                {saving ? 'Connecting...' : 'Save & Reconnect'}
              </Text>
            </Pressable>
          </ScrollView>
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
  content: {
    padding: spacing.lg,
    gap: spacing.md,
  },
  statusCard: {
    backgroundColor: colors.surface,
    borderColor: colors.border,
    borderWidth: 1,
    borderRadius: radius.md,
    padding: spacing.md,
    gap: 6,
  },
  statusRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
  },
  dot: {
    width: 9,
    height: 9,
    borderRadius: 5,
  },
  statusTitle: {
    fontSize: 14,
    fontWeight: '700',
    color: colors.ink,
  },
  statusUrl: {
    fontSize: 12,
    color: colors.inkSecondary,
  },
  optionCard: {
    backgroundColor: colors.surface,
    borderColor: colors.border,
    borderWidth: 1.5,
    borderRadius: radius.lg,
    padding: spacing.md,
    gap: 8,
  },
  optionCardSelected: {
    borderColor: colors.oPrimary,
    backgroundColor: '#FAFCFF',
  },
  optionHeader: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
  },
  optionTitle: {
    fontSize: 15,
    fontWeight: '800',
    color: colors.ink,
  },
  optionDesc: {
    fontSize: 13,
    fontWeight: '600',
    color: colors.oPrimary,
  },
  optionHint: {
    fontSize: 12.5,
    color: colors.inkSecondary,
    lineHeight: 18,
  },
  urlInput: {
    backgroundColor: colors.surfaceSubtle,
    borderColor: colors.borderStrong,
    borderWidth: 1,
    borderRadius: radius.md,
    paddingHorizontal: 12,
    paddingVertical: 10,
    fontSize: 14,
    color: colors.ink,
  },
  errorText: {
    fontSize: 12,
    fontWeight: '600',
    color: colors.danger,
  },
  saveBtn: {
    backgroundColor: colors.brand,
    borderRadius: radius.md,
    paddingVertical: 15,
    alignItems: 'center',
    marginTop: 4,
  },
  saveBtnText: {
    color: colors.inkInverse,
    fontSize: 15,
    fontWeight: '700',
  },
  disabled: {
    opacity: 0.5,
  },
  pressed: {
    opacity: 0.72,
  },
});
