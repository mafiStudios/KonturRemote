# История версий

## 1.8.0 · кандидат

- PA6 и PA8 проверяют назначение, карту и значения пресета до выбора, включая переход из защищённой ячейки. Потерянное подтверждение не приводит к повтору команды.
- Обновлены размеры пульта, микшера, индикаторов, регуляторов компрессора и поведение ползунков. Цвета индикаторов общие для всех экранов.
- Оформление переключается без пересоздания сеанса. Добавлено сезонное оформление. Светлый и тёмный варианты сохранены.
- Совместимость с подписями старых тестовых сборок не гарантирована.


| Версия | Изменения |
| --- | --- |
| DEV-PA (рабочая сборка) | [Разбор отчётов PA6 и PA8](docs/pa-feedback-1.6.7.md). Понятная диагностика профиля PA и UI-индикации для четырёх моделей. Совместимость неизвестных прошивок и задержки реального DSP ещё не подтверждены. |
| 1.6.6 (кандидат) | Пульт: режим общей громкости вместе с сабвуфером или без него; режим сохраняется, не меняет звук при переключении. Альбомный экран: неподвижный график слева, усиление/задержка/полярность и остальные настройки вправо; TOSLINK без пустой колонки. Отдельная кнопка полосы EQ, демонстрационный массовый переключатель полос, пробелы в типах фильтров. Шаг кнопок микшера сохранён 1 дБ, нижняя точка A8/C8/PA6/PA8 — выключение маршрута при явной правке. Консервативно исправлены завышенные пределы: [сверка параметров 4 моделей](docs/model-comparison-1.6.6.md). Полный автоматический прогон и аппаратная проверка впереди. |
| 1.6.5 (кандидат) | Аудит числовых границ и дробного ввода, дополнительные тесты относительной громкости, повторный прогон всех существующих проверок. [Ограничения и результаты аудита](docs/audit-1.6.5.md). Прямое сравнение двух KADSP и аппаратные проверки ещё предстоят. |
| 1.6.4 (тестовая) | Единая очередь состояния громкости, избранные пресеты, первый виджет состояния с открытием пульта и просмотр списка пресетов в режиме чтения. Реальные границы ползунков, оформление синхронизации, удалены отдельные группы усиления и добавлен отступ АЧХ. Фоновое управление виджетом и аппаратные проверки впереди. |
| 1.6.3 (тестовая) | Переработка пульта: отдельные состояния громкости, компактная горизонтальная раскладка, Mute в заголовке, выбор сабвуфера, ручной ввод и отложенный статус отправки. Компактный кроссовер и EQ, настройка состава индикаторов, обозначение демо-профилей, понятная диагностика VPN. Проверка на устройствах ещё не выполнена. |
| 1.5.2 | Пульт «Громкость» с Android-плеером, двумя вертикальными регуляторами и запуском с пульта по выбору. Исправление зависшего статуса Mute, повторное подключение с сохранением экрана и привязка групп к процессору. |
| 1.5.1 | Вкладка «Громкость», общая регулировка и сабвуфер, поканальное восстановление после глобального Mute, адаптивный опрос индикаторов, исправление заводских данных компрессора C8. |
| 1.3.1 | Обратное чтение после записи, блокировка управления и сохранение диагностики при ошибке, проверка карты адресов и коэффициентов пресета до активации. |
| 1.3 | Общий разбор настроек A8 и C8, управление каналами C8 с обратным чтением, отключение от процессора, резервные копии перед пакетной записью, отправка диагностики и сброс демо. |
| [1.1](https://github.com/mafiStudios/KonturRemote/actions/runs/48122936835) | Название «Контур» в интерфейсе, переключаемый режим планшета, 10 выходов и 8 маршрутов микшера на одном широком экране, компактная настройка эквалайзера и компрессора с индикаторами уровня. |
| [1.0](https://github.com/mafiStudios/KonturRemote/actions/runs/48103323852) | Живая настройка, широкий режим, группы усиления выходов, синхронизация каналов и кнопка «Подключиться». |
| [0.22](https://github.com/mafiStudios/KonturRemote/actions/runs/47813478325) | Кнопка сброса перенесена под усиление полосы эквалайзера. APK собран без запуска тестов. |
| [0.21](https://github.com/mafiStudios/KonturRemote/actions/runs/47808488879) | Оригинальная голубая иконка приложения Kontur Audio. |
| [0.20](https://github.com/mafiStudios/KonturRemote/actions/runs/47794681244) | Быстрый обмен с A8, восстановление после прерванной записи, крупные зоны нажатия и отдельный экран диагностики. |
| [0.19](https://github.com/mafiStudios/KonturRemote/actions/runs/47253299410) | Светлая и тёмная темы, исправления Mute и микшера, пять типов EQ и сброс полос выбранного канала. |

## Архив ранней разработки

Ниже — исторические заметки из прежнего README этой ветки.


# Kontur Remote 0.13 (экспериментальная версия)

Диагностическая версия: Wi-Fi без интернета, TCP 7001, отдельные соединения для определения модели и чтения настроек (как в успешных тестах Termux). Проверяется CRC каждого блока, идентичные повторы пропускаются с ACK, при CRC/сетевой ошибке вся операция повторяется до трёх раз. Экспорт полного BIN через Android, копирование журнала. BIN — снимок, а не проверенный формат восстановления. Никаких команд изменения звука.

GitHub Actions: Build Android APK, artifact KonturRemote-0.13-APK. Перед тестом остановить музыку и закрыть оригинальное ПО. Сравнить SHA-256 двух чтений. Реальное устройство для этой версии ещё не проверено.

Команды: 0x30 — модель, 0x41 — чтение 15005 байт (30 блоков), 0x24 — опрос (только старый replay). 0x29 и 0x45 пока не разрешены. Проверка работы команд записи требует отдельного теста на A8.

CI: PhoneReplay (отдельные сокеты, повреждённый CRC, повтор блока, точное совпадение данных) и Replay (запись исходного обмена).

## Исходный снимок

При первом чтении две независимые загрузки обязаны совпасть побайтно. Снимок и SHA-256 сохраняются в приватном каталоге и не перезаписываются. Экспортируйте ZIP наружу: удаление приложения удаляет приватную копию. При повреждении копии приложение сообщает ошибку. Это снимок команды 0x41, не подтверждённый формат восстановления пресета и не доказанная копия всех слотов. До тестирования записи сохраняйте штатный экспорт пресета в Windows отдельно. Команды записи остаются заблокированными.

## Offline decoding
Known 15005-byte layout: 18 gain records, names CP1251, gain uint32 big endian / 2^24; 20 log10. Mute raw displayed without asserting semantics. Unknown layouts rejected. Preset switch 0x45 returns a full settings transfer in captured desktop session; this changes active preset and is not a restore operation. Write commands remain blocked; no verified restore path in supplied captures.

## 0.5
Read-only preset list (0x43): ready 01, host ACK 01, 326-byte CRC-protected response, final ACK 01. Ten CP1251 names. Separate socket, not yet tested on hardware. Bytewise comparison against immutable original. No preset switching or restore commands.

## 0.6
Offline-only parameter frame generator for 8 captured parameter tuples. Regression test against 23 exact captured frames, plus range/ACK checks. No write transport exposed; Protocol.frame still rejects 0x29. UI previews gain for the three captured channels, compares decoded gain/Mute against the original. Mute semantics and delay units still require verification. No restore operation is known. Do not interpret a snapshot as a restorable preset.

## 0.7
Preset-list read now emits phase-by-phase diagnostics. READY and 326-byte response each have an absolute deadline (10 seconds by default), so a peer sending occasional partial bytes cannot extend the wait indefinitely. Preset-list failure is logged but does not discard the successfully read settings BIN. Added tests for success, missing READY and stalled partial response. Still unverified on physical A8; no write commands are sent.

## 0.8
Added timestamped phase-by-phase logs for Wi-Fi selection, TCP connect, model identification, settings header, each block/CRC/ACK, preset READY and 326-byte response. Connect timeout 5s; identify/header timeout 8s; per-block timeout 10s; settings transfer deadline 60s; overall read deadline 90s; preset READY timeout 5s and response deadline 10s. Errors distinguish settings unavailable from preset-list unavailable. Added simulated timeout tests for identify, settings header and block reads. No DSP write commands.

0.8.1 hotfix: socket read timeouts are rethrown with the exact protocol stage and partial byte count, so diagnostics retain the failed stage.

## 0.9
Offline snapshot decoder now validates the captured 0x04 delay records for 16 input/output channels and reports their raw 32-bit values alongside gain and mute. The two TOSLINK records are deliberately not labelled as delay because the captured layout uses a different record type. Delay units remain unconfirmed; values are shown as raw only. Snapshot comparison now reports raw delay changes. Regression test reconstructs all 15005 bytes from the captured desktop replay, checks every block CRC, validates 18 channels/16 delay records, and tests unknown-layout rejection. No hardware write path was added.

## 1.0
Added import-and-compare for any 15005-byte BIN against the current live read. Comparison reports known Gain/Mute/Delay fields and a byte-level diff with offsets, old/new bytes and changed ranges (first 40 ranges shown). This creates a practical offline workflow for reverse-engineering EQ/crossover/mixer fields by comparing captures after changing one control at a time. No write commands were added.

1.0.1: fixed byte-diff newlines, included raw byte differences in channel comparisons, and labels each changed byte range with its containing input/output/TOSLINK channel when the captured layout permits it.

## 1.1
Offline parser now exposes candidate PEQ triples from repeated IEEE-754 big-endian fields in the captured snapshot: 10 slots on each of 8 input channels and 15 slots on each of 8 analog output channels. The candidate tuple is frequency (Hz), Q and gain (dB), based on plausible values in the supplied capture and the documented A8 output PEQ feature. These fields are explicitly marked provisional until validated by changing one parameter in KADSP and comparing before/after BINs. TOSLINK records are not assigned PEQ fields. Snapshot comparison reports candidate PEQ changes. Tests assert observed tuples from the replay fixture. No DSP write transport was added.

1.1.1: app title and Android version metadata now match the candidate PEQ decoder release.

## 1.2
Added two output-filter frequency candidate fields found in the captured binary at fixed offsets relative to each of the eight analog output channels. Their numeric values are plausible Hz values (e.g. 65/200, 110/6000, 25/63) and are reported as A/B candidates only. The app does not label them HPF or LPF because the mapping and filter type are not yet verified. Snapshot comparisons report changes to these fields. Tests cover representative channels. No write transport was added.

1.2.1: fixed line breaks in the provisional filter-frequency report and aligned app version metadata.

## 1.2.2
Made provisional decoder fields tolerant: if a delay, PEQ or filter-frequency candidate record does not match the known capture layout, the app keeps the valid BIN and continues showing other recognized fields instead of failing the whole snapshot report. The log explicitly marks unrecognized delay/PEQ sections. Tests cover unknown records and NaN candidates. No DSP writes.

1.2.3: unknown output filter-candidate fields now fall back to raw-only display rather than aborting snapshot decoding; corrected warning line breaks.

## 1.2.4

Added structured read-only dialogs for decoded channel Gain/Mute/Delay/PEQ/filter-candidate data and the ten preset names. Wi-Fi selection now prefers the Android network with the most-specific non-default route matching the entered DSP IPv4 address; the address field accepts valid numeric IPv4 addresses rather than only 192.168.1.x. The IPv4 parser has regression tests. No DSP write commands or preset switching were enabled.

## 1.2.5

Офлайн-декодер проверяет тип и число PEQ-записей, а также адрес каждого слота по структуре сохранённого обмена. При сравнении BIN отчёт показывает смещения частоты, Q и gain изменившейся полосы, сохраняет точность Q и сообщает, с какой стороны поля PEQ или частоты фильтров не распознаны. Сравнение двух Q на выходах в тесте использует искусственные изменения сохранённого снимка. Частота, Q и gain остаются кандидатной расшифровкой, частоты A/B сохраняют нейтральные обозначения, Mute показывается в сыром виде. Смещения в BIN не являются адресами команд записи.

## 1.2.6

Редактор открывает локальный BIN без подключения к A8. Можно менять поля PEQ (частоту, Q, усиление), частоты-кандидаты фильтров A/B и Mute raw. Отчёт показывает накопленные изменения относительно исходного файла. Экспорт создаёт отдельный .bin-draft для анализа. Коэффициенты DSP не пересчитываются, отправка и восстановление через A8 недоступны.

## 0.13 — восстановление чтения
После ошибки CRC ожидаем ограниченный повтор, не подтверждая повреждённый блок. Если вместо модели пришёл остаточный блок прежнего чтения, завершаем старый обмен только после проверки CRC каждого блока, отбрасываем эти данные и заново идентифицируем устройство. RecoveryReplay проверяет оба сценария, включая 28-й блок из реального снимка. Реальный A8 после исправления ещё не проверен. Команды записи не добавлялись.


## 0.137 — запись в инициализированном сеансе

Перед изменяющими командами приложение открывает один TCP-сеанс, выполняет идентификацию 0x30, полное чтение 0x41, контрольный опрос 0x24 с проверкой CRC и только затем отправляет PEQ/срез/Mute/Gain. Это повторяет порядок исходного захвата KADSP. CI проверяет эту последовательность на симуляторе и сравнивает выбранные пакеты с захватами. Физический A8 после изменения ещё не проверен; до такой проверки запись нельзя считать гарантированной. Задержки, микшер, полярность, переименование и переключение/восстановление пресетов по-прежнему не реализованы как аппаратные операции.


## 0.138 — IN1 Gain по свежему захвату

Проба Gain IN1 использует первую командную последовательность свежего сеанса (sequence 0x0A) и точные захваченные значения 0x015F599A / 0x01699C10. Предыдущие sequence 0x10/0x13 были из середины другого длительного сеанса и не подходят как универсальные значения для нового TCP-сеанса.

## 0.139

Команда переключения Mute и состояние звука из снимка отображаются отдельно. Код 0 означает отключённый звук, 1 — включённый. Добавлены переключение Mute на IN1, запись задержек OUT1/OUT2 в захваченном диапазоне 0–2 запись Gain OUT1/OUT2 в двух захваченных точках и активация пресетов 1–10. Подробности и ограничения собраны в [матрице покрытия KADSP](docs/feature-coverage.md).

## 0.140

Обновлён главный экран. Микшер показывает входные маршруты каждого выхода и переключает маршруты OUT1 между 0 дБ и отключённым состоянием. Добавлено переименование IN1 и OUT1 с повторным чтением и проверкой изменений.

## 0.141

Добавлены переименование сохранённых слотов и экспорт десяти пресетов в KAPA из меню «Пресеты». Содержимое архива сверяется со списком слотов, данные проверяются по CRC, а номера слотов записываются в формате KADSP.

## 0.142

Неактивный слот 2–10 можно перезаписать одним пресетом из BIN, ASW или KAPA. Предыдущий слот сохраняется в экспортируемую резервную копию ASW. После отправки приложение открывает новый сеанс, проверяет активные настройки и сравнивает содержимое слота с файлом.
