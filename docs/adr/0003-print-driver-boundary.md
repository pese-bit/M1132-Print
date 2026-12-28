# ADR 0003: разделить printer driver и transport

- Статус: принято.
- Дата: 2026-11-27.

## Контекст

Текущий `PrintJob` напрямую связывает PBM generation, `foo2xqx` process и `UsbPrinter`. `UsbPrinter.find()` допускает выбор устройства без доказательства XQX compatibility.

## Решение

Ввести `PrinterProfile`, `PrinterDriver` и отдельный `PrintTransport`. `Foo2xqxDriver` отвечает за XQX/PJL; `UsbTransport` - за USB bytes/timeout/permission. Автоматический выбор разрешён только по подтверждённому профилю.

## Последствия

- Другие модели могут использовать отдельные протоколы.
- Printer Class 7 не считается доказательством языка печати.
- До появления второго подтверждённого профиля не создавать speculative drivers.
