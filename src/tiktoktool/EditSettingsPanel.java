package tiktoktool;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Swing panel for configuring optional FFmpeg crop, clarity enhancements, and visual adjustment filters.
 * Implements Scrollable so it fits cleanly inside a vertical JScrollPane without horizontal clipping.
 */
public class EditSettingsPanel extends JPanel implements Scrollable {

    private static final long serialVersionUID = 1L;

    private static final int DEFAULT_SAT_TICK = (int) Math.round(VisualEditSettings.DEFAULT_SATURATION * 100.0);
    private static final int DEFAULT_BRIGHT_TICK = (int) Math.round(VisualEditSettings.DEFAULT_BRIGHTNESS * 100.0);
    private static final int DEFAULT_CONTRAST_TICK = (int) Math.round(VisualEditSettings.DEFAULT_CONTRAST * 100.0);
    private static final int DEFAULT_SHARP_TICK = (int) Math.round(VisualEditSettings.DEFAULT_SHARPNESS * 50.0);
    private static final int DEFAULT_GRAIN_TICK = VisualEditSettings.DEFAULT_FILM_GRAIN;

    private final JCheckBox enabledCheckBox = new JCheckBox("Apply FFmpeg Visual Edits", true);
    private final JComboBox<CropRatio> cropComboBox = new JComboBox<>(CropRatio.values());

    private final JSlider saturationSlider = createSlider(0, 300, DEFAULT_SAT_TICK);
    private final JSlider brightnessSlider = createSlider(-100, 100, DEFAULT_BRIGHT_TICK);
    private final JSlider contrastSlider = createSlider(50, 200, DEFAULT_CONTRAST_TICK);
    private final JSlider sharpnessSlider = createSlider(0, 100, DEFAULT_SHARP_TICK);
    private final JSlider filmGrainSlider = createSlider(0, 50, DEFAULT_GRAIN_TICK);

    private final JCheckBox denoiseCheckBox = new JCheckBox(
            "Denoise (hqdn3d)", VisualEditSettings.DEFAULT_DENOISE_BEFORE_SHARPEN);
    private final JCheckBox upscale1080pCheckBox = new JCheckBox(
            "Upscale 1080p (Lanczos)", VisualEditSettings.DEFAULT_UPSCALE_1080P);

    private final JLabel saturationValueLabel = createValueLabel("1.10");
    private final JLabel brightnessValueLabel = createValueLabel("0.03");
    private final JLabel contrastValueLabel = createValueLabel("1.08");
    private final JLabel sharpnessValueLabel = createValueLabel("0.50");
    private final JLabel filmGrainValueLabel = createValueLabel("0");

    private final JLabel cropLabel = new JLabel("Crop Ratio:");
    private final JLabel satTitleLabel = new JLabel("Saturation:");
    private final JLabel brightTitleLabel = new JLabel("Brightness:");
    private final JLabel contrastTitleLabel = new JLabel("Contrast:");
    private final JLabel sharpTitleLabel = new JLabel("Sharpness:");
    private final JLabel grainTitleLabel = new JLabel("Film Grain:");

    private final JButton resetButton = new JButton("Reset Defaults");
    private final List<Runnable> changeListeners = new CopyOnWriteArrayList<>();

    public EditSettingsPanel() {
        super(new GridBagLayout());
        setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));

        cropComboBox.setSelectedItem(CropRatio.DEFAULT);
        enabledCheckBox.setFont(enabledCheckBox.getFont().deriveFont(Font.BOLD));
        denoiseCheckBox.setToolTipText("Apply hqdn3d=1.5:1.5:6:6 light denoising before sharpening");
        upscale1080pCheckBox.setToolTipText("Apply Lanczos 1080p upscale (scale=1080:-2:flags=lanczos) before sharpening");

        initLayout();
        wireEvents();
        updateValueLabels();
        updateControlsEnabledState();
    }

    private void initLayout() {
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 4, 4, 4);
        g.fill = GridBagConstraints.HORIZONTAL;
        g.anchor = GridBagConstraints.WEST;

        // Row 0: Enable checkbox + Reset Defaults button
        g.gridy = 0;
        g.gridx = 0;
        g.gridwidth = 2;
        g.weightx = 1.0;
        add(enabledCheckBox, g);

        g.gridx = 2;
        g.gridwidth = 1;
        g.weightx = 0.0;
        g.fill = GridBagConstraints.NONE;
        g.anchor = GridBagConstraints.EAST;
        add(resetButton, g);

        // Row 1: Crop Ratio combo
        g.gridy = 1;
        g.gridx = 0;
        g.weightx = 0.0;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.anchor = GridBagConstraints.WEST;
        add(cropLabel, g);

        g.gridx = 1;
        g.gridwidth = 2;
        g.weightx = 1.0;
        add(cropComboBox, g);

        // Row 2..6: Sliders + numeric readouts
        g.gridwidth = 1;
        addSliderRow(2, satTitleLabel, saturationSlider, saturationValueLabel);
        addSliderRow(3, brightTitleLabel, brightnessSlider, brightnessValueLabel);
        addSliderRow(4, contrastTitleLabel, contrastSlider, contrastValueLabel);
        addSliderRow(5, sharpTitleLabel, sharpnessSlider, sharpnessValueLabel);
        addSliderRow(6, grainTitleLabel, filmGrainSlider, filmGrainValueLabel);

        // Row 7: Clarity enhancement toggles
        JPanel clarityToggles = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        clarityToggles.setOpaque(false);
        clarityToggles.add(denoiseCheckBox);
        clarityToggles.add(upscale1080pCheckBox);

        g.gridy = 7;
        g.gridx = 0;
        g.gridwidth = 3;
        g.weightx = 1.0;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.anchor = GridBagConstraints.WEST;
        add(clarityToggles, g);

        // Vertical filler so rows stay top-aligned inside scroll pane
        g.gridy = 8;
        g.gridx = 0;
        g.gridwidth = 3;
        g.weightx = 1.0;
        g.weighty = 1.0;
        g.fill = GridBagConstraints.BOTH;
        JPanel spacer = new JPanel();
        spacer.setOpaque(false);
        add(spacer, g);
    }

    private void addSliderRow(int row, JLabel titleLabel, JSlider slider, JLabel valueLabel) {
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(2, 4, 2, 4);
        g.gridy = row;

        g.gridx = 0;
        g.weightx = 0.0;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.anchor = GridBagConstraints.WEST;
        add(titleLabel, g);

        g.gridx = 1;
        g.weightx = 1.0;
        g.fill = GridBagConstraints.HORIZONTAL;
        add(slider, g);

        g.gridx = 2;
        g.weightx = 0.0;
        g.fill = GridBagConstraints.NONE;
        g.anchor = GridBagConstraints.EAST;
        add(valueLabel, g);
    }

    private void wireEvents() {
        enabledCheckBox.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                updateControlsEnabledState();
                notifyChangeListeners();
            }
        });

        ActionListener notifyOnly = new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                notifyChangeListeners();
            }
        };
        cropComboBox.addActionListener(notifyOnly);
        denoiseCheckBox.addActionListener(notifyOnly);
        upscale1080pCheckBox.addActionListener(notifyOnly);

        ChangeListener sliderListener = new ChangeListener() {
            @Override
            public void stateChanged(ChangeEvent e) {
                updateValueLabels();
                notifyChangeListeners();
            }
        };
        saturationSlider.addChangeListener(sliderListener);
        brightnessSlider.addChangeListener(sliderListener);
        contrastSlider.addChangeListener(sliderListener);
        sharpnessSlider.addChangeListener(sliderListener);
        filmGrainSlider.addChangeListener(sliderListener);

        resetButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                resetDefaults();
            }
        });
    }

    private void updateValueLabels() {
        double sat = saturationSlider.getValue() / 100.0;
        double bright = brightnessSlider.getValue() / 100.0;
        double contrast = contrastSlider.getValue() / 100.0;
        double sharp = sharpnessSlider.getValue() / 50.0;
        int grain = filmGrainSlider.getValue();

        saturationValueLabel.setText(String.format(Locale.US, "%.2f", sat));
        brightnessValueLabel.setText(String.format(Locale.US, "%.2f", bright));
        contrastValueLabel.setText(String.format(Locale.US, "%.2f", contrast));
        sharpnessValueLabel.setText(String.format(Locale.US, "%.2f", sharp));
        filmGrainValueLabel.setText(String.valueOf(grain));
    }

    private void updateControlsEnabledState() {
        boolean editsOn = enabledCheckBox.isSelected();
        cropLabel.setEnabled(editsOn);
        cropComboBox.setEnabled(editsOn);
        satTitleLabel.setEnabled(editsOn);
        saturationSlider.setEnabled(editsOn);
        saturationValueLabel.setEnabled(editsOn);
        brightTitleLabel.setEnabled(editsOn);
        brightnessSlider.setEnabled(editsOn);
        brightnessValueLabel.setEnabled(editsOn);
        contrastTitleLabel.setEnabled(editsOn);
        contrastSlider.setEnabled(editsOn);
        contrastValueLabel.setEnabled(editsOn);
        sharpTitleLabel.setEnabled(editsOn);
        sharpnessSlider.setEnabled(editsOn);
        sharpnessValueLabel.setEnabled(editsOn);
        grainTitleLabel.setEnabled(editsOn);
        filmGrainSlider.setEnabled(editsOn);
        filmGrainValueLabel.setEnabled(editsOn);
        denoiseCheckBox.setEnabled(editsOn);
        upscale1080pCheckBox.setEnabled(editsOn);
    }

    public void resetDefaults() {
        cropComboBox.setSelectedItem(CropRatio.DEFAULT);
        saturationSlider.setValue(DEFAULT_SAT_TICK);
        brightnessSlider.setValue(DEFAULT_BRIGHT_TICK);
        contrastSlider.setValue(DEFAULT_CONTRAST_TICK);
        sharpnessSlider.setValue(DEFAULT_SHARP_TICK);
        filmGrainSlider.setValue(DEFAULT_GRAIN_TICK);
        denoiseCheckBox.setSelected(VisualEditSettings.DEFAULT_DENOISE_BEFORE_SHARPEN);
        upscale1080pCheckBox.setSelected(VisualEditSettings.DEFAULT_UPSCALE_1080P);
        updateValueLabels();
        notifyChangeListeners();
    }

    public VisualEditSettings getSettings() {
        CropRatio ratio = (CropRatio) cropComboBox.getSelectedItem();
        if (ratio == null) {
            ratio = CropRatio.DEFAULT;
        }
        return new VisualEditSettings(
                enabledCheckBox.isSelected(),
                ratio,
                saturationSlider.getValue() / 100.0,
                brightnessSlider.getValue() / 100.0,
                contrastSlider.getValue() / 100.0,
                sharpnessSlider.getValue() / 50.0,
                filmGrainSlider.getValue(),
                denoiseCheckBox.isSelected(),
                upscale1080pCheckBox.isSelected());
    }

    public boolean isEditsEnabled() {
        return enabledCheckBox.isSelected();
    }

    public void setEditsEnabled(boolean enabled) {
        if (enabledCheckBox.isSelected() != enabled) {
            enabledCheckBox.setSelected(enabled);
            updateControlsEnabledState();
            notifyChangeListeners();
        }
    }

    public void addSettingsChangeListener(Runnable listener) {
        if (listener != null) {
            changeListeners.add(listener);
        }
    }

    private void notifyChangeListeners() {
        for (Runnable listener : changeListeners) {
            listener.run();
        }
    }

    public JCheckBox getEnabledCheckBox() {
        return enabledCheckBox;
    }

    public JComboBox<CropRatio> getCropComboBox() {
        return cropComboBox;
    }

    public JSlider getSaturationSlider() {
        return saturationSlider;
    }

    public JSlider getBrightnessSlider() {
        return brightnessSlider;
    }

    public JSlider getContrastSlider() {
        return contrastSlider;
    }

    public JSlider getSharpnessSlider() {
        return sharpnessSlider;
    }

    public JSlider getFilmGrainSlider() {
        return filmGrainSlider;
    }

    public JCheckBox getDenoiseCheckBox() {
        return denoiseCheckBox;
    }

    public JCheckBox getUpscale1080pCheckBox() {
        return upscale1080pCheckBox;
    }

    public JButton getResetButton() {
        return resetButton;
    }

    private static JSlider createSlider(int min, int max, int value) {
        JSlider slider = new JSlider(min, max, value);
        slider.setPaintTicks(true);
        slider.setFocusable(false);
        return slider;
    }

    private static JLabel createValueLabel(String initial) {
        JLabel label = new JLabel(initial, SwingConstants.RIGHT);
        label.setFont(new Font(Font.MONOSPACED, Font.BOLD, 12));
        label.setPreferredSize(new Dimension(48, 20));
        label.setMinimumSize(new Dimension(44, 20));
        return label;
    }

    @Override
    public Dimension getPreferredScrollableViewportSize() {
        return getPreferredSize();
    }

    @Override
    public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
        return 16;
    }

    @Override
    public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
        return 48;
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
        return true;
    }

    @Override
    public boolean getScrollableTracksViewportHeight() {
        return false;
    }
}
