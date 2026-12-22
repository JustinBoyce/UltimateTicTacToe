import { useEffect, useState } from 'react';

export interface AvatarProps {
  name: string;
  avatarUrl?: string | null;
  size?: 'xs' | 'sm' | 'md' | 'lg';
  isAi?: boolean;
  isGuest?: boolean;
}

function getInitials(name: string): string {
  const cleaned = name.trim();
  if (!cleaned) return '?';
  const parts = cleaned.split(/\s+/);
  if (parts.length === 1) {
    return parts[0].slice(0, 2).toUpperCase();
  }
  return (parts[0][0] + parts[parts.length - 1][0]).toUpperCase();
}

export default function Avatar({
  name,
  avatarUrl,
  size = 'sm',
  isAi = false,
  isGuest = false,
}: AvatarProps) {
  const [imgFailed, setImgFailed] = useState(false);

  useEffect(() => {
    setImgFailed(false);
  }, [avatarUrl]);

  const showImg = Boolean(avatarUrl && !imgFailed && !isAi && !isGuest);
  const modifier = isAi ? 'avatar-ai' : isGuest ? 'avatar-guest' : 'avatar-user';

  return (
    <span
      className={`user-avatar avatar-${size} ${modifier}`}
      aria-hidden="true"
    >
      {showImg ? (
        <img
          src={avatarUrl!}
          alt=""
          referrerPolicy="no-referrer"
          onError={() => setImgFailed(true)}
          className="user-avatar-img"
        />
      ) : (
        <span className="user-avatar-fallback">
          {isAi ? 'AI' : isGuest ? 'G' : getInitials(name)}
        </span>
      )}
    </span>
  );
}
