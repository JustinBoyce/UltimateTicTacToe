export const colors = {
  // Surfaces
  background: '#F4F6FA',
  surface: '#FFFFFF',
  surfaceSubtle: '#F8FAFC',
  surfaceMuted: '#EDF1F7',

  // Typography
  ink: '#0F172A',
  inkSecondary: '#475569',
  inkMuted: '#94A3B8',
  inkInverse: '#FFFFFF',

  // Borders & Dividers
  border: '#E2E8F0',
  borderStrong: '#CBD5E1',
  gridDivider: '#CBD5E1',
  boardFrame: '#1E293B',

  // Player X (Coral Crimson)
  xPrimary: '#E11D48',
  xSoft: '#FFF1F2',
  xBorder: '#FDA4AF',

  // Player O (Cobalt Blue)
  oPrimary: '#2563EB',
  oSoft: '#EFF6FF',
  oBorder: '#93C5FD',

  // Tie / Draw
  tiePrimary: '#64748B',
  tieSoft: '#F1F5F9',

  // Semantic accents
  brand: '#0F172A',
  brandAccent: '#2563EB',
  success: '#10B981',
  successSoft: '#ECFDF5',
  warning: '#F59E0B',
  warningSoft: '#FFFBEB',
  warningBorder: '#FCD34D',
  danger: '#DC2626',
  dangerSoft: '#FEF2F2',
  dangerBorder: '#FECACA',

  // Last opponent move highlight
  lastMoveBg: '#FEF3C7',
  lastMoveBorder: '#F59E0B',
  lastMoveDot: '#D97706',

  // Macro winning line celebration
  winLineBorder: '#F59E0B',
  winLineGlow: '#FEF3C7',
} as const;

export const radius = {
  sm: 8,
  md: 12,
  lg: 16,
  xl: 20,
  pill: 999,
} as const;

export const spacing = {
  xs: 4,
  sm: 8,
  md: 12,
  lg: 16,
  xl: 20,
  xxl: 24,
} as const;
