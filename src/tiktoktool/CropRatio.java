package tiktoktool;

/**
 * Supported FFmpeg aspect crop ratios with even-dimension output guarantees.
 */
public enum CropRatio {

    RATIO_4_5("4:5 (Portrait - Default)", "crop=trunc(min(iw\\,ih*4/5)/2)*2:trunc(min(ih\\,iw*5/4)/2)*2"),
    RATIO_9_16("9:16 (Vertical)", "crop=trunc(min(iw\\,ih*9/16)/2)*2:trunc(min(ih\\,iw*16/9)/2)*2"),
    RATIO_16_9("16:9 (Landscape)", "crop=trunc(min(iw\\,ih*16/9)/2)*2:trunc(min(ih\\,iw*9/16)/2)*2"),
    RATIO_1_1("1:1 (Square)", "crop=trunc(min(iw\\,ih)/2)*2:trunc(min(iw\\,ih)/2)*2"),
    RATIO_1_5("1:5 (Ultra-Narrow)", "crop=trunc(min(iw\\,ih/5)/2)*2:trunc(min(ih\\,iw*5)/2)*2"),
    ORIGINAL("Original (No Crop)", null);

    public static final CropRatio DEFAULT = RATIO_4_5;

    private final String label;
    private final String filterExpression;

    CropRatio(String label, String filterExpression) {
        this.label = label;
        this.filterExpression = filterExpression;
    }

    public String getLabel() {
        return label;
    }

    public String getFilterExpression() {
        return filterExpression;
    }

    @Override
    public String toString() {
        return label;
    }
}
