package tiktoktool;

import java.util.Objects;

/**
 * Immutable FFmpeg visual edit configuration with range validation
 * and crisp clarity defaults.
 */
public final class VisualEditSettings {

    public static final double MIN_SATURATION = 0.0;
    public static final double MAX_SATURATION = 3.0;
    public static final double NEUTRAL_SATURATION = 1.0;
    public static final double DEFAULT_SATURATION = 1.10;

    public static final double MIN_BRIGHTNESS = -1.0;
    public static final double MAX_BRIGHTNESS = 1.0;
    public static final double NEUTRAL_BRIGHTNESS = 0.0;
    public static final double DEFAULT_BRIGHTNESS = 0.03;

    public static final double MIN_CONTRAST = 0.5;
    public static final double MAX_CONTRAST = 2.0;
    public static final double NEUTRAL_CONTRAST = 1.0;
    public static final double DEFAULT_CONTRAST = 1.08;

    public static final double MIN_SHARPNESS = 0.0;
    public static final double MAX_SHARPNESS = 2.0;
    public static final double NEUTRAL_SHARPNESS = 0.0;
    public static final double DEFAULT_SHARPNESS = 0.50;

    public static final int MIN_FILM_GRAIN = 0;
    public static final int MAX_FILM_GRAIN = 50;
    public static final int DEFAULT_FILM_GRAIN = 0;

    public static final boolean DEFAULT_DENOISE_BEFORE_SHARPEN = true;
    public static final boolean DEFAULT_UPSCALE_1080P = true;

    private final boolean enabled;
    private final CropRatio cropRatio;
    private final double saturation;
    private final double brightness;
    private final double contrast;
    private final double sharpness;
    private final int filmGrain;
    private final boolean denoiseBeforeSharpen;
    private final boolean upscale1080p;

    public VisualEditSettings(
            boolean enabled,
            CropRatio cropRatio,
            double saturation,
            double brightness,
            double sharpness,
            int filmGrain) {
        this(
                enabled,
                cropRatio,
                saturation,
                brightness,
                NEUTRAL_CONTRAST,
                sharpness,
                filmGrain,
                false,
                false);
    }

    public VisualEditSettings(
            boolean enabled,
            CropRatio cropRatio,
            double saturation,
            double brightness,
            double contrast,
            double sharpness,
            int filmGrain,
            boolean denoiseBeforeSharpen,
            boolean upscale1080p) {
        if (cropRatio == null) {
            throw new IllegalArgumentException("cropRatio must not be null.");
        }
        validateRange("saturation", saturation, MIN_SATURATION, MAX_SATURATION);
        validateRange("brightness", brightness, MIN_BRIGHTNESS, MAX_BRIGHTNESS);
        validateRange("contrast", contrast, MIN_CONTRAST, MAX_CONTRAST);
        validateRange("sharpness", sharpness, MIN_SHARPNESS, MAX_SHARPNESS);
        if (filmGrain < MIN_FILM_GRAIN || filmGrain > MAX_FILM_GRAIN) {
            throw new IllegalArgumentException(
                    "filmGrain must be between " + MIN_FILM_GRAIN + " and " + MAX_FILM_GRAIN + ", got: " + filmGrain);
        }

        this.enabled = enabled;
        this.cropRatio = cropRatio;
        this.saturation = saturation;
        this.brightness = brightness;
        this.contrast = contrast;
        this.sharpness = sharpness;
        this.filmGrain = filmGrain;
        this.denoiseBeforeSharpen = denoiseBeforeSharpen;
        this.upscale1080p = upscale1080p;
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
                DEFAULT_CONTRAST,
                DEFAULT_SHARPNESS,
                DEFAULT_FILM_GRAIN,
                DEFAULT_DENOISE_BEFORE_SHARPEN,
                DEFAULT_UPSCALE_1080P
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

    public double getContrast() {
        return contrast;
    }

    public double getSharpness() {
        return sharpness;
    }

    public int getFilmGrain() {
        return filmGrain;
    }

    public boolean isDenoiseBeforeSharpen() {
        return denoiseBeforeSharpen;
    }

    public boolean isUpscale1080p() {
        return upscale1080p;
    }

    public boolean hasActiveFilters() {
        return cropRatio != CropRatio.ORIGINAL
                || Math.abs(saturation - NEUTRAL_SATURATION) > 1e-6
                || Math.abs(brightness - NEUTRAL_BRIGHTNESS) > 1e-6
                || Math.abs(contrast - NEUTRAL_CONTRAST) > 1e-6
                || sharpness > 1e-6
                || filmGrain > 0
                || denoiseBeforeSharpen
                || upscale1080p;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof VisualEditSettings)) return false;
        VisualEditSettings that = (VisualEditSettings) o;
        return enabled == that.enabled
                && Double.compare(that.saturation, saturation) == 0
                && Double.compare(that.brightness, brightness) == 0
                && Double.compare(that.contrast, contrast) == 0
                && Double.compare(that.sharpness, sharpness) == 0
                && filmGrain == that.filmGrain
                && denoiseBeforeSharpen == that.denoiseBeforeSharpen
                && upscale1080p == that.upscale1080p
                && cropRatio == that.cropRatio;
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                enabled,
                cropRatio,
                saturation,
                brightness,
                contrast,
                sharpness,
                filmGrain,
                denoiseBeforeSharpen,
                upscale1080p);
    }

    @Override
    public String toString() {
        return "VisualEditSettings{"
                + "enabled=" + enabled
                + ", cropRatio=" + cropRatio
                + ", saturation=" + saturation
                + ", brightness=" + brightness
                + ", contrast=" + contrast
                + ", sharpness=" + sharpness
                + ", filmGrain=" + filmGrain
                + ", denoiseBeforeSharpen=" + denoiseBeforeSharpen
                + ", upscale1080p=" + upscale1080p
                + '}';
    }
}
