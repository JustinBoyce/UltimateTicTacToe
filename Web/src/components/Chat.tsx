import { useState, useEffect, useRef } from 'react';
import Avatar from './Avatar';
import { SendMessagePayload, Message } from '../types';

interface ChatProps {
  room: string;
  onSendMessage: (payload: SendMessagePayload) => void;
  messages: Message[];
  disabled?: boolean;
}

export default function Chat({ room, onSendMessage, messages, disabled }: ChatProps) {
  const [inputMessage, setInputMessage] = useState<string>('');
  const messagesEndRef = useRef<HTMLDivElement>(null);

  const scrollToBottom = () => {
    messagesEndRef.current?.scrollIntoView({ behavior: 'smooth' });
  };

  useEffect(() => {
    scrollToBottom();
  }, [messages]);

  const handleSend = () => {
    if (inputMessage.trim()) {
      onSendMessage({
        type: 'CLIENT',
        room,
        message: inputMessage.trim(),
      });
      setInputMessage('');
    }
  };

  const handleKeyPress = (e: React.KeyboardEvent) => {
    if (e.key === 'Enter' && !e.shiftKey) {
      e.preventDefault();
      handleSend();
    }
  };

  return (
    <div className="chat-container">
      <h3>Chat</h3>
      <div className="chat-messages">
        {messages.length === 0 ? (
          <p className="chat-empty">No messages yet</p>
        ) : (
          messages.map((msg, idx) => {
            const senderLabel = msg.senderName || (msg.isSelf ? 'You' : 'Opponent');
            return (
              <div
                key={idx}
                className={`chat-message ${msg.isSelf ? 'chat-message-self' : ''}`}
              >
                <div className="chat-message-header">
                  <Avatar
                    name={senderLabel}
                    avatarUrl={msg.senderAvatarUrl}
                    size="xs"
                    isGuest={senderLabel === 'Guest' && !msg.senderAvatarUrl}
                  />
                  <span className="chat-message-sender">
                    {senderLabel}
                    {msg.senderRole ? ` (${msg.senderRole})` : ''}
                  </span>
                </div>
                <span className="chat-message-text">{msg.message}</span>
              </div>
            );
          })
        )}
        <div ref={messagesEndRef} />
      </div>
      <div className="chat-input-group">
        <input
          id="chat-message-input"
          name="chatMessage"
          type="text"
          placeholder="Type a message..."
          aria-label="Chat message"
          value={inputMessage}
          onChange={(e) => setInputMessage(e.target.value)}
          onKeyPress={handleKeyPress}
          disabled={disabled}
          className="chat-input"
        />
        <button
          onClick={handleSend}
          disabled={disabled || !inputMessage.trim()}
          className="chat-send-button"
        >
          Send
        </button>
      </div>
    </div>
  );
}
