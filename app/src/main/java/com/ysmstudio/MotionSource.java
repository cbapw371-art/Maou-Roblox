package com.ysmstudio;

/** Sumber gerakan (MMD / emot Roblox) yang diubah menjadi 17 sendi COCO + orientasi badan. */
public interface MotionSource {
    /** Panjang gerakan dalam detik. */
    double duration();

    /** Sendi (ruang tampilan) pada detik t; root[3] = gerak pusat badan (meter, sumbu MMD: x kiri+). */
    double[][] sample(double sec, double[] root);

    /** Orientasi pinggul/UpBody/kepala/UpperBody dari sample() terakhir. */
    double[][] ori();

    String label();

    /** Rotasi dunia (3x3 baris-mayor, ruang tampilan, relatif pose istirahat) per sendi bernama; null = tidak tersedia. */
    default java.util.Map<String, double[]> bones() { return null; }
}
