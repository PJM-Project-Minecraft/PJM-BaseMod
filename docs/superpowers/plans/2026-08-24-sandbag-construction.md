# План реализации высоких мешков с песком

> Выполнять по TDD, не затрагивать пользовательские GUI/scaling-изменения вне необходимых точечных hunks.

## 1. Зафиксировать RED для доменной модели

1. Добавить focused-тесты новых `PlacementKind` с ID 2/3.
2. Добавить тесты `SandbagRules`: лимит 24, стоимости 1/2, точная граница, разрешённые фазы.
3. Добавить тесты ledger: размещение расходует, ручной демонтаж возвращает, разрушение не возвращает.
4. Запустить focused Gradle tests и сохранить ожидаемый compile/test RED из-за отсутствующей реализации.

## 2. Реализовать common-модель и персистентность

1. Добавить виды, чистые правила стоимости/доступности и failure reasons.
2. Реализовать `SandbagSavedData` с записями и независимым расходом по отделению.
3. Добавить `SandbagEntity`, регистрацию, NBT/synced data и authoritative lifecycle.
4. Добавить manager/service размещения с повторным raycast, support/overlap/build-zone/match/permission/capacity проверками.
5. Подключить существующий construction packet и round cleanup.
6. Запустить focused tests до GREEN.

## 3. Добавить точную геометрию и client presentation

1. Скопировать только утверждённые high wall/high corner geo/PNG assets.
2. Сгенерировать и проверить dedicated-safe OBB resource для обоих вариантов.
3. Добавить renderer с выбором модели/текстуры и preview-моделью.
4. Точечно расширить существующее radial submenu двумя пунктами и сохранить пользовательские изменения файла.
5. Добавить item icons/models и пять локализаций.

## 4. Реализовать разрушение и возврат при демонтаже

1. Подключить точный interaction hit и существующую ownership policy.
2. Ручной демонтаж удалить с refund, боевое уничтожение — без refund/drop.
3. Расширить projectile/interaction OBB seams на новую сущность без изменения поведения ралли.
4. Добавить/обновить regression tests.

## 5. Полная валидация и поставка

1. Запустить focused/full tests, `./dev-check`, `build --max-workers=1`, `verifySourceSetBoundaries`, `verifyServerJarContents`, JSON/package проверки и `git diff --check`.
2. Проверить состав и SHA собранного client JAR.
3. Атомарно заменить exact Prism 1.21.1 JAR с timestamped backup; Prism не запускать.
4. Частично проиндексировать только task hunks, не включая чужие dirty changes.
5. Без force-push синхронизироваться с `origin/main`, закоммитить/перебазировать безопасно, push и проверить remote SHA = local HEAD.
6. Отправить coordinator итог с SHA, artifact path и отметкой, что runtime acceptance остаётся за пользователем.
