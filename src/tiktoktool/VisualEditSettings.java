package tiktoktool;

import java.util.Objects;

/**
 * Immutable FFmpeg visual edit configuration with range validation.
 */
public final class VisualEditSettings {

    public static final double MIN_SATURATION = 0.0;
    public static final double MAX_SATURATION = 3.0;
    public static final double DEFAULT_SATURATION = 1.0;

    public static final double MIN_BRIGHTNESS = -1.0;
    public static final double MAX_BRIGHTNESS = 1.0;
    public static final double DEFAULT_BRIGHTNESS = 0.0;

    public static final double MIN_SHARPNESS = 0.0;
    public static final double MAX_SHARPNESS = 2.0;
    public static final double DEFAULT_SHARPNESS = 0.0;

    public static final int MIN_FILM_GRAIN = 0;
    public static final int MAX_FILM_GRAIN = 50;
    public static final int DEFAULT_FILM_GRAIN = 0;

    private final boolean enabled;
    private final CropRatio cropRatio;
    private final double saturation;
    private final double brightness;
    private final double sharpness;
    private final int filmGrain;

    public VisualEditSettings(
            boolean enabled,
            CropRatio cropRatio,
            double saturation,
            double brightness,
            double sharpness,
            int filmGrain) {
        if (cropRatio == null) {
            throw new IllegalArgumentException("cropRatio must not be null.");
        }
        validateRange("saturation", saturation, MIN_SATURATION, MAX_SATURATION);
        validateRange("brightness", brightness, MIN_BRIGHTNESS, MAX_BRIGHTNESS);
        validateRange("sharpness", sharpness, MIN_SHARPNESS, MAX_SHARPNESS);
        if (filmGrain < MIN_FILM_GRAIN || filmGrain > MAX_FILM_GRAIN) {
            throw new IllegalArgumentException(
                    "filmGrain must be between " + MIN_FILM_GRAIN + " and " + MAX_FILM_GRAIN + ", got: " + filmGrain);
        }

        this.enabled = enabled;
        this.cropRatio = cropRatio;
        this.saturation = saturation;
        this.brightness = brightness;
        this.sharpness = sharpness;
        this.filmGrain = filmGrain;
    }

    private static void validateRange(String name, double value, double min, double max) {
        if (!Double.isFinite(value) || value < min || value > max) {
            throw new IllegalArgumentException(
                    name + " must be finite and between " + min + " and " + max + ", got: " + value);
        }
    }

    public static VisualEditSettings defaults() {
        return new VisualEditSettings(
                true,
                CropRatio.DEFAULT,
                DEFAULT_SATURATION,
                DEFAULT_BRIGHTNESS,
                DEFAULT_SHARPNESS,
                DEFAULT_FILM_GRAIN
        );
    }

    public boolean isEnabled() {
        return enabled;
    }

    public CropRatio getCropRatio() {
        return cropRatio;
    }

    public double getSaturation() {
        return saturation;
    }

    public double getBrightness() {
        return brightness;
    }

    public double getSharpness() {
        return sharpness;
    }

    public int getFilmGrain() {
        return filmGrain;
    }

    public boolean hasActiveFilters() {
        return cropRatio != CropRatio.ORIGINAL
                || Math.abs(saturation - DEFAULT_SATURATION) > 1e-6
                || Math.abs(brightness - DEFAULT_BRIGHTNESS) > 1e-6
                || sharpness > 1e-6
                || filmGrain > 0;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof VisualEditSettings)) return false;
        VisualEditSettings that = (VisualEditSettings) o;
        return enabled == that.enabled
                && Double.compare(that.saturation, saturation) == 0
                && Double.compare(that.brightness, brightness) == 0
                && Double.compare(that.sharpness, sharpness) == 0
                && filmGrain == that.filmGrain
                && cropRatio == that.cropRatio;
    }

    @Override
    public int hashCode() {
        return Objects.hash(enabled, cropRatio, saturation, brightness, sharpness, filmGrain);
    }

    @Override
    public String toString() {
        return "VisualEditSettings{"
                + "enabled=" + enabled
                + ", cropRatio=" + cropRatio
                + ", saturation=" + saturation
                + ", brightness=" + brightness
                + ", sharpness=" + sharpness
                + ", filmGrain=" + filmGrain
                + '}';
    }
}
