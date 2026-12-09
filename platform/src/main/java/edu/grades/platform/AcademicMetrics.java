package edu.grades.platform;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** 教师展示和学生成绩单共用同一套五分制与学分加权口径。 */
public final class AcademicMetrics {
    private AcademicMetrics() {}

    public static BigDecimal gradePoint(int score) {
        if (score < 0 || score > 100) throw new IllegalArgumentException("score out of range");
        if (score < 60) return BigDecimal.ZERO.setScale(1);
        return BigDecimal.valueOf((score - 50) / 10.0).setScale(1, RoundingMode.HALF_UP);
    }

    public static Double weightedAverage(List<? extends Entry> entries) {
        if (entries.isEmpty()) return null;
        BigDecimal credits = entries.stream().map(Entry::credits).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (credits.signum() == 0) return null;
        BigDecimal total = entries.stream().map(entry -> BigDecimal.valueOf(entry.score()).multiply(entry.credits()))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        return total.divide(credits, 1, RoundingMode.HALF_UP).doubleValue();
    }

    public static Double gpa(List<? extends Entry> entries) {
        if (entries.isEmpty()) return null;
        BigDecimal credits = entries.stream().map(Entry::credits).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (credits.signum() == 0) return null;
        BigDecimal points = entries.stream().map(entry -> gradePoint(entry.score()).multiply(entry.credits()))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        return points.divide(credits, 2, RoundingMode.HALF_UP).doubleValue();
    }

    public record Entry(int score, BigDecimal credits) {}
}
