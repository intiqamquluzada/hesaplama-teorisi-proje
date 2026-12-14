# Yükleme protokolü izleyicisi

Hesaplama Teorisi proje çalışması: parçalı dosya yükleme (multipart upload) API'lerinde protokol
ihlallerinin sonlu otomatlarla çalışma zamanında tespiti.

Her yükleme oturumu Σ = {init, part, complete, abort, list} alfabesi üzerinde bir kelimedir.
Yükleme servisinin önündeki izleyici, her `uploadId` için bir DFA örneği yürütür ve protokol dışı
çağrıyı controller'a ulaşmadan reddeder.

    L = init list* ( abort | part (part | list)* (complete | abort) )

## Çalıştırma

Gereken: Java 17+ ve Maven.

    mvn spring-boot:run

Sonra http://localhost:8080 adresini açın. Varsayılan olarak oturum durumu bellekte tutulur,
kurulum gerekmez.

Durumu Redis'te tutmak için:

    docker compose up -d
    mvn spring-boot:run -Dspring-boot.run.profiles=redis

Testler: `mvn test`

## API

| Sembol   | İstek                                              |
|----------|----------------------------------------------------|
| init     | `POST /uploads?fileName=video.mp4`                 |
| part     | `PUT /uploads/{uploadId}/parts/{n}` (gövde: ham bayt) |
| complete | `POST /uploads/{uploadId}/complete?expectedParts=N` |
| abort    | `DELETE /uploads/{uploadId}`                       |
| list     | `GET /uploads/{uploadId}/parts`                    |

Protokol dışı çağrı `409` döner; gövdede okunan sembol, geçiş (`from`, `to`), hüküm ve açıklama
bulunur. Hiç `init` görmemiş bir kimlik `404` döner.

    curl -X POST "localhost:8080/uploads?fileName=a.bin"
    curl -X POST "localhost:8080/uploads/<id>/complete?expectedParts=0"   # 409: parçasız complete

## Dersle bağlantısı

| Konu | Kodda nerede |
|------|--------------|
| DFA tanımı M = (Q, Σ, δ, q0, F) | `automata/Dfa.java`, `automata/UploadProtocol.java` |
| Minimizasyon (tablo doldurma), 6 durum → 5 durum | `Dfa.minimize()` |
| Düzgün olmayan kural (parça sayısı eşitliği, aⁿbⁿ) | `ProtocolMonitor.event()` içindeki sayaç kontrolü |
| Üç değerli hüküm (geçerli / ihlal / henüz belli değil) | `monitor/Verdict.java`, `ProtocolMonitor.verdictOf()` |
| Zaman aşımıyla sızıntı tespiti | `ProtocolMonitor.sweepLeaks()`, `web/LeakDetector.java` |
| Parametrik izleme (uploadId başına otomat örneği) | `monitor/SessionStore.java`, `store/RedisSessionStore.java` |
| HTTP isteği → sembol | `web/ProtocolInterceptor.java` |

## İki çalışma modu

- **Oturum tuzağa düşer** (`STRICT`, varsayılan): ihlal oturumu kalıcı olarak tuzak durumuna taşır.
  Saf izleyici davranışı; hüküm geri alınamaz.
- **Yalnızca istek reddedilir** (`ENFORCE`): çağrı reddedilir, oturumun durumu değişmez.
  Servisin gördüğü iz her zaman geçerli bir ön ek olarak kalır.

Mod ve sızıntı zaman aşımı arayüzden ya da `application.yml` içinden değiştirilebilir.

## Yapı

    automata/   Symbol, Dfa (minimizasyon dahil), UploadProtocol   -> Spring'e bağımlı değil
    monitor/    ProtocolMonitor, UploadSession, SessionStore, EventLog -> Spring'e bağımlı değil
    store/      RedisSessionStore (Lua ile atomik karşılaştır-ve-yaz)
    storage/    PartStorage (parçalar diskte)
    web/        ProtocolInterceptor, UploadController, MonitorController, SseHub, LeakDetector
    resources/static/   arayüz (derleme adımı yok: index.html, app.css, app.js)

Yazı tipleri (STIX Two Text, Onest) SIL Open Font License ile `static/fonts/` altında gelir;
arayüz internet bağlantısı olmadan da çalışır.
