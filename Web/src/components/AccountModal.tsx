import { useEffect, useState, FormEvent } from 'react';
import Avatar from './Avatar';
import GoogleSignInButton from './GoogleSignInButton';
import type {
  AccountSummary,
  AuthUser,
  MatchStatsBucket,
} from '../types';

export interface AccountModalProps {
  isOpen: boolean;
  onClose: () => void;
  authUser: AuthUser | null;
  authBusy: boolean;
  authError: string | null;
  googleConfiguredOnServer: boolean;
  googleNonce: string | null;
  isConnected: boolean;
  inRoom: boolean;
  accountSummary: AccountSummary | null;
  accountSummaryLoading: boolean;
  onSignInWithGoogle: (idToken: string) => void;
  onSignOut: () => void;
  onUpdateDisplayName: (displayName: string) => void;
  onFetchAccountSummary: (options?: { offset?: number; append?: boolean }) => void;
  onDismissAuthError: () => void;
}

type StatsTab = 'overall' | 'pvp' | 'ai';

function formatWinRate(bucket: MatchStatsBucket): string {
  if (!bucket || bucket.played === 0) return '—';
  return `${Math.round((bucket.wins / bucket.played) * 100)}%`;
}

function formatEndedAt(iso: string | null): string {
  if (!iso) return '';
  try {
    const date = new Date(iso);
    return date.toLocaleString(undefined, {
      month: 'short',
      day: 'numeric',
      hour: 'numeric',
      minute: '2-digit',
    });
  } catch {
    return '';
  }
}

function formatDifficultyLabel(difficulty: string | null): string {
  if (!difficulty) return '';
  return difficulty.charAt(0) + difficulty.slice(1).toLowerCase();
}

export default function AccountModal({
  isOpen,
  onClose,
  authUser,
  authBusy,
  authError,
  googleConfiguredOnServer,
  googleNonce,
  isConnected,
  inRoom,
  accountSummary,
  accountSummaryLoading,
  onSignInWithGoogle,
  onSignOut,
  onUpdateDisplayName,
  onFetchAccountSummary,
  onDismissAuthError,
}: AccountModalProps) {
  const [draftName, setDraftName] = useState(authUser?.displayName ?? '');
  const [localError, setLocalError] = useState<string | null>(null);
  const [justSaved, setJustSaved] = useState(false);
  const [statsTab, setStatsTab] = useState<StatsTab>('overall');

  useEffect(() => {
    if (authUser) {
      setDraftName(authUser.displayName);
    }
  }, [authUser?.displayName, authUser?.id]);

  useEffect(() => {
    if (isOpen && authUser) {
      setLocalError(null);
      setJustSaved(false);
      onFetchAccountSummary({ offset: 0, append: false });
    }
  }, [isOpen, authUser?.id, onFetchAccountSummary]);

  useEffect(() => {
    if (!isOpen) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        onClose();
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [isOpen, onClose]);

  useEffect(() => {
    if (!authBusy && justSaved && authError) {
      setJustSaved(false);
    }
  }, [authBusy, authError, justSaved]);

  if (!isOpen) return null;

  const trimmedDraft = draftName.trim().replace(/ +/g, ' ');
  const isDirty = Boolean(authUser && trimmedDraft !== authUser.displayName);

  const handleSaveName = (e: FormEvent) => {
    e.preventDefault();
    setLocalError(null);
    if (!authUser) return;
    if (trimmedDraft.length < 2 || trimmedDraft.length > 24) {
      setLocalError('Display name must be between 2 and 24 characters.');
      return;
    }
    setJustSaved(true);
    onUpdateDisplayName(trimmedDraft);
  };

  const activeBucket: MatchStatsBucket = accountSummary?.stats
    ? accountSummary.stats[statsTab]
    : { played: 0, wins: 0, losses: 0, draws: 0 };

  const recentMatches = accountSummary?.recentMatches ?? [];

  return (
    <div
      className="modal-backdrop"
      onClick={(e) => {
        if (e.target === e.currentTarget) onClose();
      }}
      role="presentation"
    >
      <div
        className="account-modal"
        role="dialog"
        aria-modal="true"
        aria-labelledby="account-modal-title"
      >
        <div className="account-modal-header">
          <h2 id="account-modal-title">
            {authUser ? 'Account & Stats' : 'Sign in to Ultimate Tic Tac Toe'}
          </h2>
          <button
            type="button"
            className="modal-close-button"
            onClick={onClose}
            aria-label="Close account modal"
          >
            ×
          </button>
        </div>

        {(authError || localError) && (
          <div
            className="auth-error-banner"
            onClick={() => {
              setLocalError(null);
              onDismissAuthError();
            }}
          >
            ⚠️ {localError ?? authError} (click to dismiss)
          </div>
        )}

        {!authUser ? (
          <div className="account-guest-panel">
            <p className="account-guest-description">
              Signing in is optional — you can always play as a Guest. Sign in with
              Google to unlock:
            </p>
            <ul className="account-perks-list">
              <li>Custom display name &amp; avatar shown in rooms and chat</li>
              <li>Win / loss / draw tracking across PvP and Computer games</li>
              <li>Persistent recent match history across devices</li>
            </ul>
            {inRoom ? (
              <p className="account-in-room-note">
                Leave your current room to sign in.
              </p>
            ) : (
              <div className="account-signin-cta">
                <GoogleSignInButton
                  onCredential={onSignInWithGoogle}
                  onError={(msg) => setLocalError(msg)}
                  disabled={!isConnected || authBusy}
                  googleConfiguredOnServer={googleConfiguredOnServer}
                  googleNonce={googleNonce}
                />
                {authBusy && <span className="account-busy-text">Signing in…</span>}
              </div>
            )}
          </div>
        ) : (
          <div className="account-signed-in-panel">
            <div className="account-profile-summary">
              <Avatar
                name={authUser.displayName}
                avatarUrl={authUser.avatarUrl}
                size="lg"
              />
              <div className="account-profile-meta">
                <div className="account-profile-name">{authUser.displayName}</div>
                {authUser.email && (
                  <div className="account-profile-email">{authUser.email}</div>
                )}
              </div>
              <button
                type="button"
                className="account-signout-button"
                onClick={onSignOut}
                disabled={authBusy || inRoom}
                title={inRoom ? 'Leave your current room to sign out' : 'Sign out'}
              >
                Sign out
              </button>
            </div>
            {inRoom && (
              <p className="account-in-room-note">
                Leave your current room to switch accounts or sign out.
              </p>
            )}

            <form className="account-name-form" onSubmit={handleSaveName}>
              <label htmlFor="account-display-name" className="account-form-label">
                Display Name
              </label>
              <div className="account-name-row">
                <input
                  id="account-display-name"
                  type="text"
                  value={draftName}
                  onChange={(e) => {
                    setDraftName(e.target.value);
                    setJustSaved(false);
                    setLocalError(null);
                  }}
                  maxLength={24}
                  minLength={2}
                  disabled={authBusy}
                  className="account-name-input"
                  placeholder="Your display name"
                />
                <button
                  type="submit"
                  className="account-save-button"
                  disabled={authBusy || !isDirty}
                >
                  {authBusy ? 'Saving…' : 'Save'}
                </button>
              </div>
              <div className="account-name-hint">
                <span>2–24 characters (letters, numbers, spaces, _ . &apos; -)</span>
                {justSaved && !authBusy && !authError && !isDirty && (
                  <span className="account-saved-badge">Saved!</span>
                )}
              </div>
            </form>

            <div className="account-stats-section">
              <div className="account-section-header">
                <h3>Stats</h3>
                <div className="account-stats-tabs" role="tablist" aria-label="Stats filter">
                  {([
                    ['overall', 'Overall'],
                    ['pvp', 'PvP'],
                    ['ai', 'vs AI'],
                  ] as const).map(([key, label]) => (
                    <button
                      key={key}
                      type="button"
                      role="tab"
                      aria-selected={statsTab === key}
                      className={`stats-tab-button ${statsTab === key ? 'selected' : ''}`}
                      onClick={() => setStatsTab(key)}
                    >
                      {label}
                    </button>
                  ))}
                </div>
              </div>

              <div className="account-stats-grid">
                <div className="stat-card">
                  <span className="stat-value">{activeBucket.played}</span>
                  <span className="stat-label">Played</span>
                </div>
                <div className="stat-card stat-card-win">
                  <span className="stat-value">{activeBucket.wins}</span>
                  <span className="stat-label">Wins</span>
                </div>
                <div className="stat-card stat-card-loss">
                  <span className="stat-value">{activeBucket.losses}</span>
                  <span className="stat-label">Losses</span>
                </div>
                <div className="stat-card">
                  <span className="stat-value">{activeBucket.draws}</span>
                  <span className="stat-label">Draws</span>
                </div>
                <div className="stat-card">
                  <span className="stat-value">{formatWinRate(activeBucket)}</span>
                  <span className="stat-label">Win Rate</span>
                </div>
              </div>
            </div>

            <div className="account-history-section">
              <div className="account-section-header">
                <h3>Recent Matches</h3>
                <button
                  type="button"
                  className="history-refresh-button"
                  onClick={() => onFetchAccountSummary({ offset: 0, append: false })}
                  disabled={accountSummaryLoading}
                >
                  {accountSummaryLoading ? 'Refreshing…' : 'Refresh'}
                </button>
              </div>

              {recentMatches.length === 0 ? (
                <p className="history-empty-text">
                  {accountSummaryLoading
                    ? 'Loading match history…'
                    : 'No completed matches yet. Finish a game while signed in to see it here!'}
                </p>
              ) : (
                <>
                  <ul className="match-history-list">
                    {recentMatches.map((match) => (
                      <li key={match.id} className="match-history-item">
                        <span
                          className={`match-outcome-badge outcome-${match.outcome.toLowerCase()}`}
                        >
                          {match.outcome}
                        </span>
                        <Avatar
                          name={match.opponentName}
                          avatarUrl={match.opponentAvatarUrl}
                          size="xs"
                          isAi={match.gameMode === 'AI'}
                          isGuest={
                            match.gameMode === 'PVP' &&
                            match.opponentName === 'Guest' &&
                            !match.opponentAvatarUrl
                          }
                        />
                        <div className="match-history-details">
                          <div className="match-history-title">
                            vs <strong>{match.opponentName}</strong>
                            {match.isDebugModified && (
                              <span
                                className="match-debug-tag"
                                title="Round used test state and is excluded from official stats"
                              >
                                Test
                              </span>
                            )}
                          </div>
                          <div className="match-history-meta">
                            <span>Played as {match.myRole}</span>
                            <span>·</span>
                            <span>
                              {match.gameMode === 'AI'
                                ? `AI (${formatDifficultyLabel(match.aiDifficulty)})`
                                : `PvP · ${match.roomCode}`}
                            </span>
                            <span>·</span>
                            <span>{match.moveCount} moves</span>
                            {match.endedAt && (
                              <>
                                <span>·</span>
                                <span>{formatEndedAt(match.endedAt)}</span>
                              </>
                            )}
                          </div>
                        </div>
                      </li>
                    ))}
                  </ul>
                  {accountSummary?.hasMore && (
                    <button
                      type="button"
                      className="history-load-more-button"
                      disabled={accountSummaryLoading}
                      onClick={() =>
                        onFetchAccountSummary({
                          offset: recentMatches.length,
                          append: true,
                        })
                      }
                    >
                      {accountSummaryLoading ? 'Loading…' : 'Load More Matches'}
                    </button>
                  )}
                </>
              )}
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
