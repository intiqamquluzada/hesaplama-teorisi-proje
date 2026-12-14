package dev.intigam.upmon.monitor;

public enum MonitorMode {
    /** İzleyici: protokol dışı çağrı oturumu kalıcı olarak tuzak durumuna taşır. */
    STRICT,
    /** Koruyucu: protokol dışı çağrı reddedilir, oturumun durumu değişmez. */
    ENFORCE
}
