<!-- lang:uk -->
### Що нового у v2.5.4

- **Прогнозист для поточного активного вікна:** оцінює ризик відключення прямо під час чинного планового вікна з урахуванням залишку часу та статистики, а також коректніше працює на легких графіках і спокійних днях.
- **Надійніші push-сповіщення (FCM):** підписки на черги й датчики автоматично відновлюються після офлайну, зміни пристрою або оновлення токена.
- **Стабільніші віджети та кеш:** усунено ризик зависання віджетів при слабкому інтернеті, прибрано дублювання запитів, виправлено опівнічний кеш і переведення годинників для нагадувань.
- **Датчики:** прибрано нестабільний телефонний датчик черги `1.2` (залишено 4 стабільні точки моніторингу); користувачі `1.2` автоматично переведені на основний датчик.

<!-- lang:en -->
### What's New in v2.5.4

- **Forecaster for active windows:** evaluates outage risk right inside an ongoing scheduled window based on remaining time and recent history, with improved accuracy on lighter schedules and quiet days.
- **More reliable push notifications (FCM):** queue and sensor topic subscriptions now self-heal automatically after offline periods, device changes, or token refreshes.
- **More stable widgets & caching:** eliminated widget timeout/ANR risk on poor connections, removed duplicate network requests, fixed midnight cache edge cases, and made reminder alarms DST-safe.
- **Sensors:** removed the unstable queue `1.2` phone sensor (4 reliable monitoring points remain); queue `1.2` users automatically switch to the primary sensor.
