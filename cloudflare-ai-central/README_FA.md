# سرویس مرکزی هوش مصنوعی Cloudflare

## وضعیت
- پروژه فعال فعلی: FastKeysWork
- مدل آزمایشی: `@cf/zai-org/glm-4.7-flash`
- مسیر سلامت: `GET /health`
- مسیر API: `POST /v1/ai`
- درخواست FastKeysWork: `{"project":"fastkeyswork","task":"keyboard_suggestions","input":"متن تایپ‌شده"}`
- پاسخ: `{"ok":true,"suggestions":["...","...","..."]}`

## نصب در Cloudflare
1. یک Worker مستقل با نام `ai-central-service` بسازید؛ Worker فعلی InWorking را ویرایش یا جایگزین نکنید.
2. در تنظیمات Worker، Workers AI binding را با نام `AI` اضافه کنید.
3. فایل `index.js` را جایگزین کنید و تنظیمات `wrangler.toml` را مطابق مقادیر همین پروژه اعمال کنید؛ در Dashboard ممکن است لازم باشد Rate Limiting binding را جداگانه بسازید.
4. ابتدا فقط Save/Deploy را پس از بازبینی و تأیید کاربر انجام دهید.
5. آدرس پایه Worker (بدون مسیر) را در تنظیمات FastKeysWork وارد کنید؛ برنامه خودش مسیر `/v1/ai` را اضافه می‌کند.

## کنترل هزینه و امنیت
- هیچ API token یا APP secret داخل APK قرار نمی‌گیرد.
- Worker از محدودیت تقریبی ۲۰ درخواست در دقیقه برای هر IP استفاده می‌کند.
- Workers AI در پلن Free روزانه ۱۰٬۰۰۰ Neurons سهمیه دارد؛ پس از اتمام سهمیه، درخواست‌ها باید متوقف شوند. پلن پولی یا پرداخت خودکار را فعال نکنید.
- این نمونه یک endpoint عمومی است؛ rate limit محافظت پایه است، نه احراز هویت قوی. آدرس Worker را عمومی منتشر نکنید و در صورت نیاز به استفاده گسترده، پیش از فعال‌سازی عمومی، کنترل دسترسی قوی‌تری طراحی شود.
- هنگام فعال‌بودن AI، حداکثر ۲۴۰ نویسه آخر متن قبل از مکان‌نما برای استنتاج به Cloudflare ارسال می‌شود؛ از واردکردن گذرواژه، اطلاعات بانکی یا داده حساس خودداری شود.
- InWorking و AndroidGitHubTransfer هنوز در این Worker فعال نشده‌اند؛ مسیرهایشان عمداً پاسخ 501 می‌دهند تا بعداً جداگانه طراحی و تأیید شوند.

## آزمایش دستی
`GET https://<worker-name>.<account-subdomain>.workers.dev/health`

`POST https://<worker-name>.<account-subdomain>.workers.dev/v1/ai`
با Content-Type برابر application/json و بدنه نمونه بالا.
