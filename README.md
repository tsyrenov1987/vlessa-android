# Vlessa for Android

[Google Play](https://play.google.com/store/apps/details?id=app.vlessa) · core: [farvater-core](https://github.com/tsyrenov1987/farvater-core)

Vlessa — VPN-клиент для Android, который я делаю один. Своих серверов в нём нет: вставляете подписку своего сервиса или ключи серверов, и приложение подключается.

Зачем ещё один клиент? Мне надоело, что большинство клиентов показывают «подключено», когда туннель на деле не работает. Vlessa пишет «подключено» только после того, как через туннель реально пришли данные. Сервер она выбирает по тому, что через него проходит, а не по пингу. Если путь отваливается, переходит на следующий сама.

Ядро называется Kilvater, оно написано на Go с нуля, без Xray и sing-box, и лежит в отдельном открытом репозитории farvater-core. Здесь код самого приложения: экраны на Compose, VPN-сервис, разбор подписок и выбор приложений.

Это открытая для чтения версия кода. Из неё убрано то, что относится к конкретным провайдерам: их коды доступа, запасные адреса и отправка журнала подключений. Всё остальное совпадает с версией в Google Play.

---

**English.** Vlessa is a VPN client for Android that I build on my own. It has no servers of its own: you paste your
provider's subscription or server keys and it connects. It says "connected" only after real data has come back through
the tunnel, and it picks a server by proven delivery, not by ping. The core (Kilvater, Go, written from scratch, no Xray
or sing-box) lives in [farvater-core](https://github.com/tsyrenov1987/farvater-core); this repository is the app around it.

This is the read-only edition of the source. What belongs to particular providers (their access codes, spare addresses
and the connection journal they receive) is stubbed out; the rest is the code of the Play build.

## How it fits together

```
apps ──► VPN interface ──► hev-socks5-tunnel ──SOCKS5──► switchboard (farvater-core) ──► paths
          (0.0.0.0/0, ::/0)   (JNI, mapped DNS)     127.0.0.1       receipts · brain · breaker
```

- `FarvaterVpnService` brings things up in order: catalogue → switchboard → delivery proof → VPN interface →
  packet loop. Until the proof passes, the phone's network is left alone.
- The app excludes itself from the VPN, so the core's connections to the paths go out directly.
- DNS is answered by hev's mapped DNS (fake addresses from 100.64.0.0/10), so the switchboard receives names
  and names resolve at the exit. AAAA queries get no answers. UDP reaches the switchboard inside TCP (one loopback
  connection per app socket); QUIC (UDP/443) is refused, so apps fall back to TCP.
- olcrtc:// paths (olcRTC: TCP through a video call) are run by the app. `OlcHost` starts olcRTC's own program
  (`libolcrtc.so`) as a separate process, so its crash cannot take the tunnel down, only while the core wants the
  call: in a restricted network, while the path leads, or when the catalogue has nothing else. The core gets the
  call's loopback SOCKS5 door once a request through it has come back.
- The subscription URL is kept app-private with the last good copy, used when the URL is unreachable.

## Build

```
git clone --recursive https://github.com/tsyrenov1987/vlessa-android
git clone https://github.com/tsyrenov1987/farvater-core      # next to it, or set FARVATER_CORE
cd vlessa-android
scripts/build-core.sh          # farvater-core → app/libs/farvater-core.aar, olcRTC → app/libs/olc, assets/licenses.txt
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

`build-core.sh` needs Go, upstream gomobile (`golang.org/x/mobile`), the Android NDK 27 and JDK 17. It runs
`scripts/build-olc.sh`, which builds olcRTC (pinned upstream commit) with the NDK's clang. All native libraries are
16 KB page aligned.

## License

The source is published for reading and review; all rights reserved. The core,
[farvater-core](https://github.com/tsyrenov1987/farvater-core), is Apache-2.0. Third-party components and their
licenses are listed in the app (menu → Open-source licenses) and in `licenses/`.
