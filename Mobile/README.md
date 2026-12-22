# Ultimate Tic Tac Toe — iOS / Mobile App (Expo)

React Native + Expo (TypeScript) mobile client for Ultimate Tic Tac Toe, built to preview live on iPhone via **Expo Go** from Windows and ship TestFlight / App Store builds via **EAS Build**.

## Features

- **Play with a Friend (PvP)**: Create 6-character rooms, copy or share invites via the native iOS Share Sheet, and play live over Socket.IO.
- **Play vs Computer (AI)**: Full difficulty (`Easy`, `Medium`, `Hard`) and role (`X`, `O`, `Random`) selection backed by the server AI engine.
- **Mobile-First 9×9 Board**: Responsive board sizing for iPhone SE through iPhone Pro Max and iPad, active sub-board highlighting, bold won/tied sub-board overlays, opponent last-move amber indicator, winning macro line highlight, and iOS haptic feedback.
- **Auto-Reconnect**: Persists your `playerToken` in `AsyncStorage` and automatically reconnects when returning from background (e.g., after texting your room code in iMessage).
- **In-Room Chat & Move History**: iMessage-style chat modal with unread badge counter, inline history scrubber bar, and full move-list sheet.
- **Flexible Backend Switching**: Connects to the deployed Railway production API (`https://utttapi-production.up.railway.app`) by default, with an in-app **Server Settings** sheet to point at a local LAN backend.

## Quick Start on iPhone (from Windows)

1. Install **Expo Go** from the iOS App Store on your iPhone.
2. Start the Expo dev server on this PC:
   ```powershell
   cd Mobile
   npm start
   ```
   *(If your iPhone and PC are on different networks or Windows Firewall blocks LAN traffic, run `npx expo start --tunnel` instead.)*
3. Scan the QR code with your iPhone's Camera app to open it directly in Expo Go.

## Connecting to a Local API over LAN

By default the mobile app connects to the deployed Railway production API so you can play immediately without running the backend locally.

To test against your local Spring Boot API on this PC:
1. Start the local API bound to all network interfaces:
   ```powershell
   $env:SOCKET_SERVER_HOST="0.0.0.0"
   $env:SPRING_PROFILES_ACTIVE="local"
   .\API\mvnw.cmd -f API/pom.xml spring-boot:run
   ```
2. Find your PC's Wi-Fi IPv4 address (`ipconfig`), e.g. `192.168.1.50`.
3. In the mobile app, tap the **Server** icon in the top-right header, choose **Custom / Local LAN API**, enter `http://192.168.1.50:8085`, and tap **Save & Reconnect**.

## Building for TestFlight / App Store (No Mac Required)

`Mobile/eas.json` is pre-configured for Expo Application Services (EAS) cloud iOS builds:

```powershell
cd Mobile
npx eas-cli@latest login
npx eas-cli@latest build --platform ios --profile preview
```

## Scripts

- `npm start` — Start Expo dev server (scan QR in Expo Go)
- `npm run typecheck` — Run TypeScript strict type checking (`tsc --noEmit`)
- `npm test` — Run unit tests for the game engine and replay logic
