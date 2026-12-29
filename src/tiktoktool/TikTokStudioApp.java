package tiktoktool;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import javax.swing.event.TableModelEvent;
import javax.swing.event.TableModelListener;
import javax.swing.table.TableColumnModel;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.ParseException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Unified Java 11+ Swing desktop application for fetching TikTok profile videos,
 * downloading selected videos via yt-dlp, and optionally applying FFmpeg visual edits
 * with real-time animated progress.
 */
public class TikTokStudioApp extends JFrame {

    private static final long serialVersionUID = 1L;

    private static final String EMPTY_DETAIL_TEXT =
            "Fetch a TikTok profile or video URL above, then click any row in the table to inspect its full details.";

    private final TikTokToolController controller;

    private final JTextField usernameField = new JTextField();
    private final JSpinner limitSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 1000, 10));
    private final AccentButton fetchButton = new AccentButton(
            "Fetch Videos",
            new Color(0, 118, 204),
            new Color(0, 100, 178),
            new Color(0, 84, 150));
    private final AccentButton runAllButton = new AccentButton(
            "Run All-in-One",
            new Color(147, 51, 234),
            new Color(126, 34, 206),
            new Color(107, 33, 168));

    private final JTextField saveFolderField = new JTextField(
            Paths.get(System.getProperty("user.home"), "Downloads").toString());
    private final JButton browseFolderButton = new JButton("Browse...");
    private final JLabel toolStatusLabel = new JLabel("Tools: checking yt-dlp and ffmpeg...");

    private final JButton selectAllButton = new JButton("Select All");
    private final JButton deselectAllButton = new JButton("Deselect All");
    private final JLabel selectionCountLabel = new JLabel("0 of 0 selected");

    private final VideoTableModel tableModel = new VideoTableModel();
    private final JTable videoTable = new JTable(tableModel);

    private final EditSettingsPanel editSettingsPanel = new EditSettingsPanel();
    private final JTextArea detailArea = new JTextArea(6, 40);
    private final JTextArea logArea = new JTextArea(8, 40);
    private final JTabbedPane rightTabs = new JTabbedPane();

    private final AnimatedProgressBar progressBar = new AnimatedProgressBar();
    private final javax.swing.JCheckBox skipDownloadedCheckBox = new javax.swing.JCheckBox("Skip Already Downloaded", true);
    private final javax.swing.JCheckBox narrationCheckBox = new javax.swing.JCheckBox("Narration / Original Media", true);
    private final javax.swing.JCheckBox trackAttributionCheckBox = new javax.swing.JCheckBox("Track Attribution (CSV)", true);
    private final JButton cancelButton = new JButton("Cancel");
    private final AccentButton downloadButton = new AccentButton(
            "Download Selected",
            new Color(34, 139, 78),
            new Color(27, 117, 65),
            new Color(21, 95, 52));

    private final Object workerThreadLock = new Object();
    private final AtomicBoolean toolCheckCancelFlag = new AtomicBoolean(false);
    private AtomicBoolean activeCancelFlag = new AtomicBoolean(false);
    private volatile Thread activeWorkerThread;
    private volatile Thread toolCheckWorkerThread;
    private SwingWorker<?, ?> activeWorker;
    private SwingWorker<TikTokToolController.ToolCheckResult, Void> toolCheckWorker;
    private boolean busy;
    private boolean showCompletionDialogs = true;

    public TikTokStudioApp() {
        this(new TikTokToolController());
    }

    public TikTokStudioApp(TikTokToolController controller) {
        super("TikTok Studio - Profile Fetcher & FFmpeg Editor");
        if (controller == null) {
            throw new IllegalArgumentException("controller must not be null.");
        }
        this.controller = controller;

        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        setMinimumSize(new Dimension(1060, 720));
        setSize(new Dimension(1180, 780));
        setLocationRelativeTo(null);
        applyWindowIcon();

        initUI();
        wireEvents();
        updateActionStates();
        startAsyncToolCheck();
    }

    private void applyWindowIcon() {
        try {
            java.net.URL res = TikTokStudioApp.class.getResource("/assets/logo.png");
            java.awt.image.BufferedImage icon = null;
            if (res != null) {
                icon = javax.imageio.ImageIO.read(res);
            } else {
                File f = new File("assets", "logo.png");
                if (f.exists()) {
                    icon = javax.imageio.ImageIO.read(f);
                }
            }
            if (icon != null) {
                setIconImage(icon);
            }
        } catch (Exception ignored) {
            // Optional icon; continue without failing startup.
        }
    }

    private void initUI() {
        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBorder(new EmptyBorder(10, 12, 10, 12));

        root.add(buildTopPanel(), BorderLayout.NORTH);
        root.add(buildCenterSplitPane(), BorderLayout.CENTER);
        root.add(buildBottomBar(), BorderLayout.SOUTH);

        setContentPane(root);
    }

    private JPanel buildTopPanel() {
        JPanel topPanel = new JPanel(new GridBagLayout());
        topPanel.setBorder(BorderFactory.createCompoundBorder(
                new TitledBorder("Profile Source & Save Destination"),
                new EmptyBorder(4, 8, 6, 8)));

        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(4, 4, 4, 4);
        g.fill = GridBagConstraints.HORIZONTAL;
        g.anchor = GridBagConstraints.WEST;

        // Row 0: Username/URL, Max Videos, Fetch button
        g.gridy = 0;
        g.gridx = 0;
        g.weightx = 0.0;
        topPanel.add(new JLabel("Username / URL:"), g);

        g.gridx = 1;
        g.weightx = 1.0;
        usernameField.setToolTipText("Enter a TikTok username (e.g. @tiktok) or a tiktok.com profile/video URL");
        usernameField.setPreferredSize(new Dimension(260, 28));
        topPanel.add(usernameField, g);

        JPanel rightFetchControls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        rightFetchControls.add(new JLabel("Max Videos:"));
        limitSpinner.setPreferredSize(new Dimension(68, 28));
        rightFetchControls.add(limitSpinner);
        fetchButton.setPreferredSize(new Dimension(118, 30));
        rightFetchControls.add(fetchButton);
        runAllButton.setPreferredSize(new Dimension(132, 30));
        runAllButton.setToolTipText("Fetch profile, download, apply crisp FFmpeg edits + 60s trim + voiceover, and log attribution in one click");
        rightFetchControls.add(runAllButton);

        g.gridx = 2;
        g.weightx = 0.0;
        g.fill = GridBagConstraints.NONE;
        g.anchor = GridBagConstraints.EAST;
        topPanel.add(rightFetchControls, g);

        // Row 1: Save Folder, Browse button, Tool Status
        g.gridy = 1;
        g.gridx = 0;
        g.weightx = 0.0;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.anchor = GridBagConstraints.WEST;
        topPanel.add(new JLabel("Save Folder:"), g);

        g.gridx = 1;
        g.weightx = 1.0;
        saveFolderField.setPreferredSize(new Dimension(260, 28));
        topPanel.add(saveFolderField, g);

        JPanel rightFolderControls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        browseFolderButton.setPreferredSize(new Dimension(92, 28));
        rightFolderControls.add(browseFolderButton);
        toolStatusLabel.setFont(toolStatusLabel.getFont().deriveFont(Font.PLAIN, 11.5f));
        toolStatusLabel.setForeground(new Color(148, 163, 184));
        rightFolderControls.add(toolStatusLabel);

        g.gridx = 2;
        g.weightx = 0.0;
        g.fill = GridBagConstraints.NONE;
        g.anchor = GridBagConstraints.EAST;
        topPanel.add(rightFolderControls, g);

        return topPanel;
    }

    private JSplitPane buildCenterSplitPane() {
        JPanel tableContainer = buildVideoListPanel();
        JSplitPane bottomSplit = buildBottomSplitPane();

        JSplitPane verticalSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, tableContainer, bottomSplit);
        verticalSplit.setResizeWeight(0.56);
        verticalSplit.setContinuousLayout(true);
        verticalSplit.setBorder(null);
        return verticalSplit;
    }

    private JPanel buildVideoListPanel() {
        JPanel panel = new JPanel(new BorderLayout(6, 6));
        panel.setBorder(BorderFactory.createCompoundBorder(
                new TitledBorder("Fetched Videos"),
                new EmptyBorder(4, 6, 6, 6)));

        JPanel headerBar = new JPanel(new BorderLayout(8, 0));
        JPanel selectionButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        selectionButtons.add(selectAllButton);
        selectionButtons.add(deselectAllButton);
        headerBar.add(selectionButtons, BorderLayout.WEST);

        selectionCountLabel.setFont(selectionCountLabel.getFont().deriveFont(Font.BOLD));
        selectionCountLabel.setForeground(new Color(125, 211, 252));
        headerBar.add(selectionCountLabel, BorderLayout.EAST);

        videoTable.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
        TableRowSorter<VideoTableModel> sorter = new TableRowSorter<>(tableModel);
        java.util.Comparator<String> countComparator = TikTokStudioApp::compareFormattedCounts;
        sorter.setComparator(VideoTableModel.COL_LIKES, countComparator);
        sorter.setComparator(VideoTableModel.COL_SHARES, countComparator);
        sorter.setComparator(VideoTableModel.COL_VIEWS, countComparator);
        videoTable.setRowSorter(sorter);
        videoTable.setFillsViewportHeight(true);
        videoTable.setGridColor(new Color(51, 65, 85));
        videoTable.setRowHeight(26);
        videoTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        videoTable.getTableHeader().setReorderingAllowed(false);

        TableColumnModel cm = videoTable.getColumnModel();
        cm.getColumn(VideoTableModel.COL_SELECT).setPreferredWidth(55);
        cm.getColumn(VideoTableModel.COL_SELECT).setMaxWidth(65);
        cm.getColumn(VideoTableModel.COL_INDEX).setPreferredWidth(40);
        cm.getColumn(VideoTableModel.COL_INDEX).setMaxWidth(55);
        cm.getColumn(VideoTableModel.COL_TITLE).setPreferredWidth(190);
        cm.getColumn(VideoTableModel.COL_DESCRIPTION).setPreferredWidth(230);
        cm.getColumn(VideoTableModel.COL_HASHTAGS).setPreferredWidth(160);
        cm.getColumn(VideoTableModel.COL_LIKES).setPreferredWidth(80);
        cm.getColumn(VideoTableModel.COL_SHARES).setPreferredWidth(80);
        cm.getColumn(VideoTableModel.COL_VIEWS).setPreferredWidth(90);
        cm.getColumn(VideoTableModel.COL_URL).setPreferredWidth(200);

        JScrollPane tableScroll = new JScrollPane(videoTable);

        panel.add(headerBar, BorderLayout.NORTH);
        panel.add(tableScroll, BorderLayout.CENTER);
        return panel;
    }

    private JSplitPane buildBottomSplitPane() {
        JScrollPane editScroll = new JScrollPane(
                editSettingsPanel,
                JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        editScroll.setBorder(BorderFactory.createEmptyBorder());
        editScroll.getVerticalScrollBar().setUnitIncrement(16);

        JPanel editContainer = new JPanel(new BorderLayout());
        editContainer.setBorder(new TitledBorder("FFmpeg Visual Edits (Optional)"));
        editContainer.add(editScroll, BorderLayout.CENTER);
        editContainer.setMinimumSize(new Dimension(340, 180));

        detailArea.setEditable(false);
        detailArea.setLineWrap(true);
        detailArea.setWrapStyleWord(true);
        detailArea.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        detailArea.setBorder(new EmptyBorder(6, 8, 6, 8));
        detailArea.setText(EMPTY_DETAIL_TEXT);
        JScrollPane detailScroll = new JScrollPane(detailArea);

        logArea.setEditable(false);
        logArea.setLineWrap(true);
        logArea.setWrapStyleWord(true);
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        logArea.setBackground(new Color(24, 26, 30));
        logArea.setForeground(new Color(220, 225, 230));
        logArea.setCaretColor(Color.WHITE);
        logArea.setBorder(new EmptyBorder(6, 8, 6, 8));
        JScrollPane logScroll = new JScrollPane(logArea);

        rightTabs.addTab("Selected Video Details", detailScroll);
        rightTabs.addTab("Activity Log", logScroll);
        rightTabs.setMinimumSize(new Dimension(380, 180));

        JSplitPane horizontalSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, editContainer, rightTabs);
        horizontalSplit.setResizeWeight(0.42);
        horizontalSplit.setContinuousLayout(true);
        horizontalSplit.setBorder(null);
        return horizontalSplit;
    }

    private JPanel buildBottomBar() {
        JPanel bottom = new JPanel(new BorderLayout(10, 4));
        bottom.setBorder(new EmptyBorder(2, 0, 0, 0));

        JPanel workflowBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        skipDownloadedCheckBox.setToolTipText("Never re-download videos already present in the save folder or recorded in .downloaded_ids.txt");
        workflowBar.add(skipDownloadedCheckBox);
        workflowBar.add(narrationCheckBox);
        workflowBar.add(trackAttributionCheckBox);
        bottom.add(workflowBar, BorderLayout.NORTH);

        bottom.add(progressBar, BorderLayout.CENTER);

        JPanel actionButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        cancelButton.setPreferredSize(new Dimension(92, 32));
        cancelButton.setEnabled(false);
        downloadButton.setPreferredSize(new Dimension(196, 32));
        actionButtons.add(cancelButton);
        actionButtons.add(downloadButton);

        bottom.add(actionButtons, BorderLayout.EAST);
        return bottom;
    }

    private void wireEvents() {
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                shutdownAndDispose();
            }
        });

        ActionListener fetchAction = new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                startFetching();
            }
        };
        fetchButton.addActionListener(fetchAction);
        usernameField.addActionListener(fetchAction);

        runAllButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                startAllInOne();
            }
        });

        browseFolderButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                chooseSaveFolder();
            }
        });

        selectAllButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                tableModel.selectAll();
                updateSelectionReadout();
            }
        });

        deselectAllButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                tableModel.deselectAll();
                updateSelectionReadout();
            }
        });

        tableModel.addTableModelListener(new TableModelListener() {
            @Override
            public void tableChanged(TableModelEvent e) {
                updateSelectionReadout();
            }
        });

        videoTable.getSelectionModel().addListSelectionListener(new ListSelectionListener() {
            @Override
            public void valueChanged(ListSelectionEvent e) {
                if (!e.getValueIsAdjusting()) {
                    updateSelectedVideoDetails();
                }
            }
        });

        editSettingsPanel.addSettingsChangeListener(new Runnable() {
            @Override
            public void run() {
                updateDownloadButtonLabel();
            }
        });

        cancelButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                cancelActiveOperation();
            }
        });

        downloadButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                startDownloading();
            }
        });
    }

    private void startAsyncToolCheck() {
        toolCheckCancelFlag.set(false);
        toolCheckWorker = new SwingWorker<TikTokToolController.ToolCheckResult, Void>() {
            @Override
            protected TikTokToolController.ToolCheckResult doInBackground() {
                registerToolCheckWorkerThread();
                try {
                    if (toolCheckCancelFlag.get() || isCancelled()) {
                        return null;
                    }
                    return controller.checkTools();
                } finally {
                    unregisterToolCheckWorkerThread();
                }
            }

            @Override
            protected void done() {
                if (toolCheckCancelFlag.get() || isCancelled()) {
                    return;
                }
                try {
                    TikTokToolController.ToolCheckResult result = get();
                    String ytText = result.isYtDlpAvailable()
                            ? "yt-dlp: OK (" + shortenVersion(result.getYtDlpStatus().getVersionText()) + ")"
                            : "yt-dlp: MISSING";
                    String ffText = result.isFfmpegAvailable()
                            ? "ffmpeg: OK"
                            : "ffmpeg: MISSING (needed only for edits)";
                    toolStatusLabel.setText(ytText + "  |  " + ffText);
                    if (!result.isYtDlpAvailable()) {
                        toolStatusLabel.setForeground(new Color(248, 113, 113));
                        appendLog("[preflight] " + result.getYtDlpStatus().getErrorMessage());
                    } else if (!result.isFfmpegAvailable()) {
                        toolStatusLabel.setForeground(new Color(251, 191, 36));
                        appendLog("[preflight] " + result.getFfmpegStatus().getErrorMessage());
                    } else {
                        toolStatusLabel.setForeground(new Color(74, 222, 128));
                    }
                } catch (Exception ex) {
                    toolStatusLabel.setText("Tool check failed");
                    toolStatusLabel.setForeground(new Color(248, 113, 113));
                }
            }
        };
        toolCheckWorker.execute();
    }

    private void chooseSaveFolder() {
        JFileChooser chooser = new JFileChooser(saveFolderField.getText().trim());
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            File selected = chooser.getSelectedFile();
            if (selected != null) {
                Path chosenPath = selected.toPath();
                try {
                    controller.validateSaveDirectory(chosenPath);
                    saveFolderField.setText(chosenPath.toString());
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(
                            this,
                            ex.getMessage(),
                            "Invalid Save Folder",
                            JOptionPane.WARNING_MESSAGE);
                }
            }
        }
    }

    private void startFetching() {
        if (busy) {
            return;
        }
        try {
            limitSpinner.commitEdit();
        } catch (ParseException ignored) {
            // Fall back to last valid committed spinner value.
        }

        final String rawInput = usernameField.getText();
        try {
            TikTokMetadataParser.normalizeProfileUrl(rawInput);
        } catch (IllegalArgumentException ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Invalid Input", JOptionPane.WARNING_MESSAGE);
            usernameField.requestFocusInWindow();
            return;
        }

        final int maxVideos = ((Number) limitSpinner.getValue()).intValue();
        tableModel.clear();
        detailArea.setText(EMPTY_DETAIL_TEXT);
        updateSelectionReadout();
        logArea.setText("");

        final AtomicBoolean workerCancelFlag = new AtomicBoolean(false);
        activeCancelFlag = workerCancelFlag;
        setBusy(true);
        progressBar.setProgressState(true, true, -1.0, "Fetching profile metadata...");

        SwingWorker<List<VideoMetadata>, Object> worker = new SwingWorker<List<VideoMetadata>, Object>() {
            @Override
            protected List<VideoMetadata> doInBackground() throws Exception {
                BooleanSupplier cancelSupplier = new BooleanSupplier() {
                    @Override
                    public boolean getAsBoolean() {
                        return workerCancelFlag.get() || isCancelled();
                    }
                };
                registerActiveWorkerThread(cancelSupplier);
                try {
                    return controller.fetchProfile(
                            rawInput,
                            maxVideos,
                            new Consumer<VideoMetadata>() {
                                @Override
                                public void accept(VideoMetadata meta) {
                                    publish(meta);
                                }
                            },
                            new Consumer<TikTokToolController.ProgressUpdate>() {
                                @Override
                                public void accept(TikTokToolController.ProgressUpdate update) {
                                    publish(update);
                                }
                            },
                            new Consumer<String>() {
                                @Override
                                public void accept(String logLine) {
                                    publish(logLine);
                                }
                            },
                            cancelSupplier);
                } finally {
                    unregisterActiveWorkerThread();
                }
            }

            @Override
            protected void process(List<Object> chunks) {
                if (workerCancelFlag.get() || isCancelled() || activeWorker != this) {
                    return;
                }
                for (Object item : chunks) {
                    if (item instanceof VideoMetadata) {
                        tableModel.addVideo((VideoMetadata) item);
                    } else if (item instanceof TikTokToolController.ProgressUpdate) {
                        applyProgressUpdate((TikTokToolController.ProgressUpdate) item);
                    } else if (item instanceof String) {
                        appendLog((String) item);
                    }
                }
            }

            @Override
            protected void done() {
                if (activeWorker != this) {
                    return;
                }
                activeWorker = null;
                setBusy(false);
                if (workerCancelFlag.get() || isCancelled()) {
                    progressBar.setProgressState(false, false, 0.0, "Cancelled");
                    appendLog("Fetch cancelled.");
                    return;
                }
                try {
                    List<VideoMetadata> fetched = get();
                    progressBar.setProgressState(
                            false, false, 100.0, "Loaded " + fetched.size() + " video(s)");
                    appendLog("Loaded " + fetched.size() + " video(s).");
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    if (cause instanceof CancellationException || cause instanceof InterruptedException) {
                        progressBar.setProgressState(false, false, 0.0, "Cancelled");
                        appendLog("Fetch cancelled.");
                    } else {
                        progressBar.setProgressState(false, false, 0.0, "Fetch failed");
                        appendLog("ERROR: " + cause.getMessage());
                        showOutcomeDialog(cause.getMessage(), "Fetch Failed", JOptionPane.ERROR_MESSAGE);
                    }
                }
            }
        };

        activeWorker = worker;
        worker.execute();
    }

    private Integer promptVideoLimit(int maxAvailable, String promptTitle) {
        String allLabel = maxAvailable > 0 ? "All (" + maxAvailable + ")" : "All";
        String[] choices = {"10", "20", "50", allLabel, "Custom..."};
        String message = maxAvailable > 0
                ? "How many videos do you want to process? (" + maxAvailable + " selected)"
                : "How many videos do you want to download & process in this All-in-One run?";
        int pick = JOptionPane.showOptionDialog(
                this,
                message,
                promptTitle,
                JOptionPane.DEFAULT_OPTION,
                JOptionPane.QUESTION_MESSAGE,
                null,
                choices,
                choices[0]);
        if (pick == JOptionPane.CLOSED_OPTION) {
            return null;
        }
        if (pick == 0) {
            return Integer.valueOf(10);
        }
        if (pick == 1) {
            return Integer.valueOf(20);
        }
        if (pick == 2) {
            return Integer.valueOf(50);
        }
        if (pick == 3) {
            return Integer.valueOf(maxAvailable > 0 ? maxAvailable : 0);
        }
        String defaultVal = maxAvailable > 0 ? String.valueOf(maxAvailable) : "20";
        String input = JOptionPane.showInputDialog(
                this,
                maxAvailable > 0
                        ? "Enter number of videos to process (1 - " + maxAvailable + "):"
                        : "Enter number of videos to process (0 = all):",
                defaultVal);
        if (input == null) {
            return null;
        }
        try {
            int parsed = Integer.parseInt(input.trim());
            if (maxAvailable > 0 ? parsed < 1 : parsed < 0) {
                throw new NumberFormatException();
            }
            return Integer.valueOf(parsed);
        } catch (NumberFormatException ex) {
            JOptionPane.showMessageDialog(
                    this,
                    "Please enter a valid number.",
                    "Invalid Number",
                    JOptionPane.WARNING_MESSAGE);
            return null;
        }
    }

    private void startAllInOne() {
        if (busy) {
            return;
        }
        final String rawInput = usernameField.getText().trim();
        try {
            TikTokMetadataParser.normalizeProfileUrl(rawInput);
        } catch (IllegalArgumentException ex) {
            JOptionPane.showMessageDialog(
                    this,
                    ex.getMessage(),
                    "Invalid TikTok Input",
                    JOptionPane.WARNING_MESSAGE);
            usernameField.requestFocusInWindow();
            return;
        }

        String folderText = saveFolderField.getText().trim();
        if (folderText.isEmpty()) {
            folderText = Paths.get(System.getProperty("user.home"), "Downloads").toString();
            saveFolderField.setText(folderText);
        }

        final Path saveDir;
        try {
            saveDir = controller.validateSaveDirectory(Paths.get(folderText));
        } catch (InvalidPathException ex) {
            JOptionPane.showMessageDialog(
                    this,
                    "Invalid save folder path: " + ex.getMessage(),
                    "Invalid Save Folder",
                    JOptionPane.WARNING_MESSAGE);
            return;
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(
                    this,
                    ex.getMessage(),
                    "Invalid Save Folder",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }

        final Integer chosenLimit = promptVideoLimit(0, "All-in-One Limit");
        if (chosenLimit == null) {
            return;
        }

        startAllInOneWithLimit(rawInput, saveDir, chosenLimit.intValue());
    }

    void startAllInOneWithLimit(final String rawInput, final Path saveDir, final int targetCount) {
        if (busy) {
            return;
        }

        final VisualEditSettings settings = editSettingsPanel.getSettings();
        final boolean doNarration = narrationCheckBox.isSelected();
        final boolean skipDownloaded = skipDownloadedCheckBox.isSelected();
        final boolean trackAttribution = trackAttributionCheckBox.isSelected();
        final int effectiveFetchLimit = computeAllInOneFetchLimit(targetCount, skipDownloaded);
        final AtomicBoolean workerCancelFlag = new AtomicBoolean(false);
        final AttributionTracker attributionTracker = new AttributionTracker(saveDir, trackAttribution);
        final Consumer<VideoMetadata> onVideoSucceeded = attributionTracker.asCallback();
        activeCancelFlag = workerCancelFlag;

        tableModel.clear();
        detailArea.setText(EMPTY_DETAIL_TEXT);
        setBusy(true);
        progressBar.setProgressState(true, true, -1.0, "All-in-One: fetching profile...");

        SwingWorker<TikTokToolController.DownloadSummary, Object> worker =
                new SwingWorker<TikTokToolController.DownloadSummary, Object>() {
                    @Override
                    protected TikTokToolController.DownloadSummary doInBackground() throws Exception {
                        BooleanSupplier cancelSupplier = new BooleanSupplier() {
                            @Override
                            public boolean getAsBoolean() {
                                return workerCancelFlag.get() || isCancelled();
                            }
                        };
                        registerActiveWorkerThread(cancelSupplier);
                        try {
                            final java.util.Set<String> alreadyDone = skipDownloaded
                                    ? TikTokToolController.loadDownloadedIds(saveDir)
                                    : java.util.Collections.<String>emptySet();
                            final java.util.Set<String> seenWhileFetching = new java.util.LinkedHashSet<>(alreadyDone);
                            final java.util.concurrent.atomic.AtomicInteger newCountWhileFetching =
                                    new java.util.concurrent.atomic.AtomicInteger(0);
                            final AtomicBoolean stopFetchEarly = new AtomicBoolean(false);

                            List<VideoMetadata> fetched = controller.fetchProfile(
                                    rawInput,
                                    effectiveFetchLimit,
                                    new Consumer<VideoMetadata>() {
                                        @Override
                                        public void accept(VideoMetadata video) {
                                            publish(video);
                                            if (targetCount > 0) {
                                                String key = TikTokToolController.buildDedupKey(video);
                                                boolean isDup = skipDownloaded && !key.isEmpty()
                                                        && seenWhileFetching.contains(key);
                                                if (!isDup) {
                                                    if (skipDownloaded && !key.isEmpty()) {
                                                        seenWhileFetching.add(key);
                                                    }
                                                    if (newCountWhileFetching.incrementAndGet() >= targetCount) {
                                                        stopFetchEarly.set(true);
                                                    }
                                                }
                                            }
                                        }
                                    },
                                    new Consumer<TikTokToolController.ProgressUpdate>() {
                                        @Override
                                        public void accept(TikTokToolController.ProgressUpdate update) {
                                            if (update.getStage() != TikTokToolController.Stage.COMPLETED) {
                                                publish(update);
                                            }
                                        }
                                    },
                                    new Consumer<String>() {
                                        @Override
                                        public void accept(String logLine) {
                                            publish(logLine);
                                        }
                                    },
                                    new BooleanSupplier() {
                                        @Override
                                        public boolean getAsBoolean() {
                                            return stopFetchEarly.get();
                                        }
                                    },
                                    cancelSupplier);

                            if (fetched.isEmpty()) {
                                throw new IllegalStateException("No videos were found for: " + rawInput);
                            }

                            TikTokToolController.BatchSelection selection =
                                    TikTokToolController.selectDownloadBatch(
                                            fetched, alreadyDone, skipDownloaded, targetCount);
                            int preSkipped = selection.getPreSkippedCount();
                            List<VideoMetadata> candidates = selection.getCandidates();

                            if (candidates.isEmpty()) {
                                publish("[All-in-One] All " + fetched.size() + " fetched video(s) were already downloaded.");
                                return new TikTokToolController.DownloadSummary(
                                        java.util.Collections.<Path>emptyList(),
                                        fetched.size(),
                                        0,
                                        preSkipped,
                                        java.util.Collections.<String>emptyList(),
                                        java.util.Collections.<VideoMetadata>emptyList());
                            }

                            publish(selection.getSelectedIndices());
                            publish("[All-in-One] Processing " + candidates.size() + " new video(s)"
                                    + (preSkipped > 0 ? " (" + preSkipped + " already downloaded skipped)" : "")
                                    + "...");

                            TikTokToolController.DownloadSummary inner = controller.downloadAndProcess(
                                    candidates,
                                    saveDir,
                                    settings,
                                    doNarration,
                                    skipDownloaded,
                                    onVideoSucceeded,
                                    new Consumer<TikTokToolController.ProgressUpdate>() {
                                        @Override
                                        public void accept(TikTokToolController.ProgressUpdate update) {
                                            publish(update);
                                        }
                                    },
                                    new Consumer<String>() {
                                        @Override
                                        public void accept(String logLine) {
                                            publish(logLine);
                                        }
                                    },
                                    cancelSupplier);

                            if (preSkipped <= 0) {
                                return inner;
                            }
                            return new TikTokToolController.DownloadSummary(
                                    inner.getOutputFiles(),
                                    inner.getTotalAttempted() + preSkipped,
                                    inner.getFailedCount(),
                                    inner.getSkippedDuplicateCount() + preSkipped,
                                    inner.getFailureDetails(),
                                    inner.getSucceededVideos());
                        } finally {
                            unregisterActiveWorkerThread();
                        }
                    }

                    @Override
                    protected void process(List<Object> chunks) {
                        if (workerCancelFlag.get() || isCancelled() || activeWorker != this) {
                            return;
                        }
                        for (Object item : chunks) {
                            if (item instanceof VideoMetadata) {
                                tableModel.addVideo((VideoMetadata) item);
                            } else if (item instanceof List) {
                                @SuppressWarnings("unchecked")
                                List<Integer> indices = (List<Integer>) item;
                                for (Integer idx : indices) {
                                    int r = idx.intValue();
                                    if (r >= 0 && r < tableModel.getRowCount()) {
                                        tableModel.setSelected(r, true);
                                    }
                                }
                            } else if (item instanceof TikTokToolController.ProgressUpdate) {
                                applyProgressUpdate((TikTokToolController.ProgressUpdate) item);
                            } else if (item instanceof String) {
                                appendLog((String) item);
                            }
                        }
                    }

                    @Override
                    protected void done() {
                        if (activeWorker != this) {
                            return;
                        }
                        activeWorker = null;
                        setBusy(false);
                        if (workerCancelFlag.get() || isCancelled()) {
                            progressBar.setProgressState(false, false, 0.0, "Cancelled");
                            appendLog("All-in-One operation cancelled.");
                            reportAttributionOutcome(attributionTracker);
                            return;
                        }
                        try {
                            TikTokToolController.DownloadSummary summary = get();
                            int dupes = summary.getSkippedDuplicateCount();
                            int failed = summary.getFailedCount();
                            int succeeded = summary.getTotalAttempted() - dupes - failed;
                            String doneMsg = formatCompletionSummary(succeeded, summary.getTotalAttempted(), dupes, failed);
                            progressBar.setProgressState(false, false, 100.0, doneMsg);
                            appendLog("All-in-One complete! " + doneMsg + " -> " + saveDir);
                            if (failed > 0 || attributionTracker.getFailedCount() > 0) {
                                rightTabs.setSelectedIndex(1);
                            }
                            reportAttributionOutcome(attributionTracker);
                            showOutcomeDialog(
                                    doneMsg + "\nSave folder: " + saveDir
                                            + (failed > 0 || attributionTracker.getFailedCount() > 0
                                                    ? "\n\nCheck the Activity Log tab for failed item details."
                                                    : ""),
                                    "All-in-One Complete",
                                    JOptionPane.INFORMATION_MESSAGE);
                        } catch (Exception ex) {
                            Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                            if (cause instanceof CancellationException || cause instanceof InterruptedException) {
                                progressBar.setProgressState(false, false, 0.0, "Cancelled");
                                appendLog("All-in-One operation cancelled.");
                                reportAttributionOutcome(attributionTracker);
                            } else {
                                progressBar.setProgressState(false, false, 0.0, "Error");
                                appendLog("ERROR: " + cause.getMessage());
                                reportAttributionOutcome(attributionTracker);
                                showOutcomeDialog(
                                        cause.getMessage(),
                                        "All-in-One Failed",
                                        JOptionPane.ERROR_MESSAGE);
                            }
                        }
                    }
                };

        activeWorker = worker;
        worker.execute();
    }

    private void startDownloading() {
        if (busy) {
            return;
        }
        final List<VideoMetadata> allSelected = getSelectedVideosInViewOrder();
        if (allSelected.isEmpty()) {
            JOptionPane.showMessageDialog(
                    this,
                    "Please check at least one video to download.",
                    "No Videos Selected",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }

        final int chosenLimit;
        if (allSelected.size() > 1) {
            Integer chosen = promptVideoLimit(allSelected.size(), "Download Limit");
            if (chosen == null) {
                return;
            }
            chosenLimit = chosen.intValue();
        } else {
            chosenLimit = 0;
        }

        String folderText = saveFolderField.getText().trim();
        if (folderText.isEmpty()) {
            folderText = Paths.get(System.getProperty("user.home"), "Downloads").toString();
            saveFolderField.setText(folderText);
        }

        final Path saveDir;
        try {
            saveDir = controller.validateSaveDirectory(Paths.get(folderText));
        } catch (InvalidPathException ex) {
            JOptionPane.showMessageDialog(
                    this,
                    "Invalid save folder path: " + ex.getMessage(),
                    "Invalid Save Folder",
                    JOptionPane.WARNING_MESSAGE);
            return;
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(
                    this,
                    ex.getMessage(),
                    "Invalid Save Folder",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }

        startDownloadingWithLimit(allSelected, saveDir, chosenLimit);
    }

    void startDownloadingWithLimit(
            final List<VideoMetadata> selectedVideos,
            final Path saveDir,
            final int chosenLimit) {
        if (busy || selectedVideos == null || selectedVideos.isEmpty()) {
            return;
        }
        final List<VideoMetadata> selectedSnapshot = new java.util.ArrayList<>(selectedVideos);
        final VisualEditSettings settings = editSettingsPanel.getSettings();
        final boolean doNarration = narrationCheckBox.isSelected();
        final boolean skipDownloaded = skipDownloadedCheckBox.isSelected();
        final boolean trackAttribution = trackAttributionCheckBox.isSelected();
        final AtomicBoolean workerCancelFlag = new AtomicBoolean(false);
        final AttributionTracker attributionTracker = new AttributionTracker(saveDir, trackAttribution);
        final Consumer<VideoMetadata> onVideoSucceeded = attributionTracker.asCallback();
        activeCancelFlag = workerCancelFlag;
        setBusy(true);
        progressBar.setProgressState(true, true, -1.0, "Preparing download...");

        SwingWorker<TikTokToolController.DownloadSummary, Object> worker =
                new SwingWorker<TikTokToolController.DownloadSummary, Object>() {
                    @Override
                    protected TikTokToolController.DownloadSummary doInBackground() throws Exception {
                        BooleanSupplier cancelSupplier = new BooleanSupplier() {
                            @Override
                            public boolean getAsBoolean() {
                                return workerCancelFlag.get() || isCancelled();
                            }
                        };
                        registerActiveWorkerThread(cancelSupplier);
                        try {
                            java.util.Set<String> alreadyDone = skipDownloaded
                                    ? TikTokToolController.loadDownloadedIds(saveDir)
                                    : java.util.Collections.<String>emptySet();
                            TikTokToolController.BatchSelection selection =
                                    TikTokToolController.selectDownloadBatch(
                                            selectedSnapshot, alreadyDone, skipDownloaded, chosenLimit);
                            int preSkipped = selection.getPreSkippedCount();
                            List<VideoMetadata> toProcess = selection.getCandidates();

                            if (toProcess.isEmpty()) {
                                publish("All " + selectedSnapshot.size() + " selected video(s) were already downloaded.");
                                return new TikTokToolController.DownloadSummary(
                                        java.util.Collections.<Path>emptyList(),
                                        selectedSnapshot.size(),
                                        0,
                                        preSkipped,
                                        java.util.Collections.<String>emptyList(),
                                        java.util.Collections.<VideoMetadata>emptyList());
                            }
                            if (preSkipped > 0) {
                                publish("Processing " + toProcess.size() + " new video(s) ("
                                        + preSkipped + " already downloaded skipped)...");
                            }

                            TikTokToolController.DownloadSummary inner = controller.downloadAndProcess(
                                    toProcess,
                                    saveDir,
                                    settings,
                                    doNarration,
                                    skipDownloaded,
                                    onVideoSucceeded,
                                    new Consumer<TikTokToolController.ProgressUpdate>() {
                                        @Override
                                        public void accept(TikTokToolController.ProgressUpdate update) {
                                            publish(update);
                                        }
                                    },
                                    new Consumer<String>() {
                                        @Override
                                        public void accept(String logLine) {
                                            publish(logLine);
                                        }
                                    },
                                    cancelSupplier);

                            if (preSkipped <= 0) {
                                return inner;
                            }
                            return new TikTokToolController.DownloadSummary(
                                    inner.getOutputFiles(),
                                    inner.getTotalAttempted() + preSkipped,
                                    inner.getFailedCount(),
                                    inner.getSkippedDuplicateCount() + preSkipped,
                                    inner.getFailureDetails(),
                                    inner.getSucceededVideos());
                        } finally {
                            unregisterActiveWorkerThread();
                        }
                    }

                    @Override
                    protected void process(List<Object> chunks) {
                        if (workerCancelFlag.get() || isCancelled() || activeWorker != this) {
                            return;
                        }
                        for (Object item : chunks) {
                            if (item instanceof TikTokToolController.ProgressUpdate) {
                                applyProgressUpdate((TikTokToolController.ProgressUpdate) item);
                            } else if (item instanceof String) {
                                appendLog((String) item);
                            }
                        }
                    }

                    @Override
                    protected void done() {
                        if (activeWorker != this) {
                            return;
                        }
                        activeWorker = null;
                        setBusy(false);
                        if (workerCancelFlag.get() || isCancelled()) {
                            progressBar.setProgressState(false, false, 0.0, "Cancelled");
                            appendLog("Operation cancelled.");
                            reportAttributionOutcome(attributionTracker);
                            return;
                        }
                        try {
                            TikTokToolController.DownloadSummary summary = get();
                            int dupes = summary.getSkippedDuplicateCount();
                            int failed = summary.getFailedCount();
                            int succeeded = summary.getTotalAttempted() - dupes - failed;
                            String doneMsg = formatCompletionSummary(succeeded, summary.getTotalAttempted(), dupes, failed);
                            progressBar.setProgressState(false, false, 100.0, doneMsg);
                            appendLog("All done! " + doneMsg + " -> " + saveDir);
                            if (failed > 0 || attributionTracker.getFailedCount() > 0) {
                                rightTabs.setSelectedIndex(1);
                            }
                            reportAttributionOutcome(attributionTracker);
                            showOutcomeDialog(
                                    doneMsg + "\nSave folder: " + saveDir
                                            + (failed > 0 || attributionTracker.getFailedCount() > 0
                                                    ? "\n\nCheck the Activity Log tab for failed item details."
                                                    : ""),
                                    "Download Complete",
                                    JOptionPane.INFORMATION_MESSAGE);
                        } catch (Exception ex) {
                            Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                            if (cause instanceof CancellationException || cause instanceof InterruptedException) {
                                progressBar.setProgressState(false, false, 0.0, "Cancelled");
                                appendLog("Operation cancelled.");
                                reportAttributionOutcome(attributionTracker);
                            } else {
                                progressBar.setProgressState(false, false, 0.0, "Error");
                                appendLog("ERROR: " + cause.getMessage());
                                reportAttributionOutcome(attributionTracker);
                                showOutcomeDialog(
                                        cause.getMessage(),
                                        "Processing Failed",
                                        JOptionPane.ERROR_MESSAGE);
                            }
                        }
                    }
                };

        activeWorker = worker;
        worker.execute();
    }

    private void applyProgressUpdate(TikTokToolController.ProgressUpdate update) {
        if (update == null) {
            return;
        }
        TikTokToolController.Stage stage = update.getStage();
        if (stage == TikTokToolController.Stage.FETCHING) {
            String text = update.getCurrentItemIndex() > 0
                    ? "Fetching videos... (" + update.getCurrentItemIndex() + " loaded)"
                    : "Fetching profile metadata...";
            progressBar.setProgressState(true, true, -1.0, text);
        } else if (stage == TikTokToolController.Stage.DOWNLOADING) {
            String itemPctText = String.format(Locale.US, "%.1f%%", Math.max(0.0, update.getItemPercent()));
            long overallRounded = Math.round(Math.max(0.0, update.getOverallPercent()));
            String text = "Downloading (" + update.getCurrentItemIndex() + "/" + update.getTotalItems()
                    + "): " + itemPctText + "  \u2022  Overall " + overallRounded + "%";
            progressBar.setProgressState(true, false, update.getOverallPercent(), text);
        } else if (stage == TikTokToolController.Stage.EDITING) {
            if (update.getItemPercent() < 0.0) {
                String text = "FFmpeg Editing (" + update.getCurrentItemIndex() + "/" + update.getTotalItems()
                        + "): " + update.getDetailText();
                progressBar.setProgressState(true, true, -1.0, text);
            } else {
                String itemPctText = String.format(Locale.US, "%.1f%%", update.getItemPercent());
                long overallRounded = Math.round(Math.max(0.0, update.getOverallPercent()));
                String text = "FFmpeg Editing (" + update.getCurrentItemIndex() + "/" + update.getTotalItems()
                        + "): " + itemPctText + "  \u2022  Overall " + overallRounded + "%";
                progressBar.setProgressState(true, false, update.getOverallPercent(), text);
            }
        } else if (stage == TikTokToolController.Stage.COMPLETED) {
            progressBar.setProgressState(false, false, 100.0, update.getDetailText());
        } else if (stage == TikTokToolController.Stage.CANCELLED) {
            progressBar.setProgressState(false, false, 0.0, "Cancelled");
        }
    }

    private void registerToolCheckWorkerThread() {
        synchronized (workerThreadLock) {
            Thread.interrupted();
            if (!toolCheckCancelFlag.get()) {
                toolCheckWorkerThread = Thread.currentThread();
            }
        }
    }

    private void unregisterToolCheckWorkerThread() {
        synchronized (workerThreadLock) {
            if (toolCheckWorkerThread == Thread.currentThread()) {
                toolCheckWorkerThread = null;
            }
            Thread.interrupted();
        }
    }

    private void interruptToolCheckWorkerThread() {
        synchronized (workerThreadLock) {
            Thread workerThread = toolCheckWorkerThread;
            if (workerThread != null) {
                workerThread.interrupt();
            }
        }
    }

    private void registerActiveWorkerThread(BooleanSupplier cancelled) {
        synchronized (workerThreadLock) {
            Thread.interrupted();
            if (cancelled == null || !cancelled.getAsBoolean()) {
                activeWorkerThread = Thread.currentThread();
            }
        }
    }

    private void unregisterActiveWorkerThread() {
        synchronized (workerThreadLock) {
            if (activeWorkerThread == Thread.currentThread()) {
                activeWorkerThread = null;
            }
            Thread.interrupted();
        }
    }

    private void interruptActiveWorkerThread() {
        synchronized (workerThreadLock) {
            Thread workerThread = activeWorkerThread;
            if (workerThread != null) {
                workerThread.interrupt();
            }
        }
    }

    private void cancelActiveOperation() {
        activeCancelFlag.set(true);
        cancelButton.setEnabled(false);
        progressBar.setProgressState(true, true, -1.0, "Cancelling...");
        controller.cancelActiveProcesses();
        interruptActiveWorkerThread();
    }

    public void shutdownAndDispose() {
        activeCancelFlag.set(true);
        toolCheckCancelFlag.set(true);
        controller.cancelActiveProcesses();
        interruptToolCheckWorkerThread();
        interruptActiveWorkerThread();
        if (toolCheckWorker != null && !toolCheckWorker.isDone()) {
            toolCheckWorker.cancel(false);
        }
        if (activeWorker != null && !activeWorker.isDone()) {
            activeWorker.cancel(false);
        }
        activeWorker = null;
        progressBar.stopAnimation();
        dispose();
    }

    private void showOutcomeDialog(String message, String title, int messageType) {
        if (showCompletionDialogs) {
            JOptionPane.showMessageDialog(TikTokStudioApp.this, message, title, messageType);
        }
    }

    private void setBusy(boolean isBusy) {
        this.busy = isBusy;
        updateActionStates();
    }

    private void updateActionStates() {
        fetchButton.setEnabled(!busy);
        runAllButton.setEnabled(!busy);
        usernameField.setEnabled(!busy);
        limitSpinner.setEnabled(!busy);
        saveFolderField.setEnabled(!busy);
        browseFolderButton.setEnabled(!busy);
        selectAllButton.setEnabled(!busy && tableModel.getRowCount() > 0);
        deselectAllButton.setEnabled(!busy && tableModel.getRowCount() > 0);
        skipDownloadedCheckBox.setEnabled(!busy);
        narrationCheckBox.setEnabled(!busy);
        trackAttributionCheckBox.setEnabled(!busy);
        cancelButton.setEnabled(busy);
        downloadButton.setEnabled(!busy && tableModel.getSelectedCount() > 0);
        updateDownloadButtonLabel();
    }

    private void updateSelectionReadout() {
        int selected = tableModel.getSelectedCount();
        int total = tableModel.getRowCount();
        selectionCountLabel.setText(selected + " of " + total + " selected");
        updateActionStates();
    }

    static int compareFormattedCounts(String a, String b) {
        return Long.compare(parseFormattedCount(a), parseFormattedCount(b));
    }

    static long parseFormattedCount(String text) {
        if (text == null) {
            return -1L;
        }
        String trimmed = text.trim();
        if (trimmed.isEmpty() || "-".equals(trimmed)) {
            return -1L;
        }
        try {
            return Long.parseLong(trimmed.replace(",", ""));
        } catch (NumberFormatException ex) {
            return -1L;
        }
    }

    static String formatCompletionSummary(int succeeded, int total, int dupes, int failed) {
        if (total > 0 && dupes == total) {
            return "All " + total + " video(s) already downloaded (0 new)";
        }
        if (dupes == 0 && failed == 0) {
            return "Completed " + succeeded + " video(s)";
        }
        java.util.List<String> notes = new java.util.ArrayList<>();
        if (dupes > 0) {
            notes.add(dupes + " already downloaded");
        }
        if (failed > 0) {
            notes.add(failed + " failed");
        }
        return "Completed " + succeeded + " of " + total + " video(s) (" + String.join(", ", notes) + ")";
    }

    static int computeAllInOneFetchLimit(int targetCount, boolean skipDownloaded) {
        if (targetCount > 0 && !skipDownloaded && targetCount <= 1000) {
            return targetCount;
        }
        return 0;
    }

    List<VideoMetadata> getSelectedVideosInViewOrder() {
        List<VideoMetadata> selected = new java.util.ArrayList<>();
        int rowCount = videoTable.getRowCount();
        for (int viewRow = 0; viewRow < rowCount; viewRow++) {
            int modelRow = videoTable.convertRowIndexToModel(viewRow);
            if (tableModel.isSelected(modelRow)) {
                VideoMetadata v = tableModel.getVideoAt(modelRow);
                if (v != null) {
                    selected.add(v);
                }
            }
        }
        return java.util.Collections.unmodifiableList(selected);
    }

    private static final class AttributionTracker {
        private final Path saveDir;
        private final boolean enabled;
        private final java.util.concurrent.atomic.AtomicInteger loggedCount =
                new java.util.concurrent.atomic.AtomicInteger(0);
        private final java.util.concurrent.atomic.AtomicInteger failedCount =
                new java.util.concurrent.atomic.AtomicInteger(0);
        private final java.util.concurrent.atomic.AtomicReference<String> firstError =
                new java.util.concurrent.atomic.AtomicReference<>();

        AttributionTracker(Path saveDir, boolean enabled) {
            this.saveDir = saveDir;
            this.enabled = enabled;
        }

        Consumer<VideoMetadata> asCallback() {
            if (!enabled) {
                return null;
            }
            return new Consumer<VideoMetadata>() {
                @Override
                public void accept(VideoMetadata video) {
                    if (video == null) {
                        return;
                    }
                    try {
                        appendAttributionLog(saveDir, java.util.Collections.singletonList(video));
                        loggedCount.incrementAndGet();
                    } catch (Exception ex) {
                        failedCount.incrementAndGet();
                        String msg = ex.getMessage() != null ? ex.getMessage() : ex.toString();
                        firstError.compareAndSet(null, msg);
                    }
                }
            };
        }

        Path getSaveDir() {
            return saveDir;
        }

        int getLoggedCount() {
            return loggedCount.get();
        }

        int getFailedCount() {
            return failedCount.get();
        }

        String getFirstError() {
            return firstError.get();
        }
    }

    private void reportAttributionOutcome(AttributionTracker tracker) {
        if (tracker == null) {
            return;
        }
        int logged = tracker.getLoggedCount();
        if (logged > 0 && tracker.getSaveDir() != null) {
            appendLog("[Attribution] Logged " + logged + " clip(s) to "
                    + tracker.getSaveDir().resolve("attribution.csv"));
        }
        int failed = tracker.getFailedCount();
        if (failed > 0) {
            appendLog("[Attribution] Failed to write attribution.csv for " + failed + " clip(s): "
                    + tracker.getFirstError());
        }
    }

    static Path appendAttributionLog(Path saveDir, List<VideoMetadata> videos) throws java.io.IOException {
        if (saveDir == null || videos == null || videos.isEmpty()) {
            return saveDir != null ? saveDir.resolve("attribution.csv") : null;
        }
        Path csvPath = saveDir.resolve("attribution.csv");
        String ts = java.time.Instant.now().toString();
        StringBuilder rows = new StringBuilder();
        for (VideoMetadata v : videos) {
            if (v == null) {
                continue;
            }
            String tags = v.getHashtags() != null ? String.join(" ", v.getHashtags()) : "";
            rows.append(csvEscape(ts)).append(',')
                .append(csvEscape(v.getTitle())).append(',')
                .append(csvEscape(v.getUrl())).append(',')
                .append(csvEscape(tags)).append(',')
                .append(csvEscape("AUTHORIZED_PENDING_REVIEW"))
                .append('\n');
        }
        if (rows.length() == 0) {
            return csvPath;
        }
        boolean interrupted = Thread.interrupted();
        try {
            boolean writeHeader = !java.nio.file.Files.exists(csvPath) || java.nio.file.Files.size(csvPath) == 0L;
            boolean prependNewline = false;
            if (!writeHeader) {
                try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(csvPath.toFile(), "r")) {
                    long len = raf.length();
                    if (len > 0L) {
                        raf.seek(len - 1L);
                        int lastByte = raf.read();
                        if (lastByte != '\n' && lastByte != '\r') {
                            prependNewline = true;
                        }
                    }
                }
            }
            StringBuilder sb = new StringBuilder(rows.length() + (writeHeader ? 64 : 1));
            if (writeHeader) {
                sb.append('\uFEFF').append("timestamp,title,url,hashtags,permission_status\n");
            } else if (prependNewline) {
                sb.append('\n');
            }
            sb.append(rows);
            java.nio.file.Files.writeString(
                    csvPath,
                    sb.toString(),
                    java.nio.charset.StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.APPEND);
            return csvPath;
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    void writeAttributionLog(Path saveDir, List<VideoMetadata> videos) {
        if (saveDir == null || videos == null || videos.isEmpty()) {
            return;
        }
        int validCount = 0;
        for (VideoMetadata v : videos) {
            if (v != null) {
                validCount++;
            }
        }
        if (validCount == 0) {
            return;
        }
        try {
            Path csvPath = appendAttributionLog(saveDir, videos);
            appendLog("[Attribution] Logged " + validCount + " clip(s) to " + csvPath);
        } catch (Exception ex) {
            appendLog("[Attribution] Failed to write attribution.csv: " + ex.getMessage());
        }
    }

    static String csvEscape(String value) {
        if (value == null) return "\"\"";
        String cleaned = value.replace("\r", " ").replace("\n", " ");
        if (!cleaned.isEmpty()) {
            char first = cleaned.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t') {
                cleaned = "'" + cleaned;
            }
        }
        return "\"" + cleaned.replace("\"", "\"\"") + "\"";
    }

    private void updateDownloadButtonLabel() {
        if (editSettingsPanel.isEditsEnabled()) {
            downloadButton.setText("Download & Edit Selected");
        } else {
            downloadButton.setText("Download Selected");
        }
    }

    private void updateSelectedVideoDetails() {
        int viewRow = videoTable.getSelectedRow();
        if (viewRow < 0) {
            detailArea.setText(EMPTY_DETAIL_TEXT);
            return;
        }
        int modelRow = videoTable.convertRowIndexToModel(viewRow);
        VideoMetadata v = tableModel.getVideoAt(modelRow);
        if (v == null) {
            detailArea.setText(EMPTY_DETAIL_TEXT);
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("Title: ").append(v.getTitle()).append('\n');
        if (!v.getUploader().isEmpty()) {
            sb.append("Creator: ").append(v.getUploader()).append('\n');
        }
        sb.append("Likes: ").append(VideoMetadata.formatCount(v.getLikes()))
                .append("  |  Shares: ").append(VideoMetadata.formatCount(v.getShares()))
                .append("  |  Views: ").append(VideoMetadata.formatCount(v.getViews()));
        if (v.getDurationSeconds() != null) {
            sb.append("  |  Duration: ").append(v.getDurationSeconds()).append('s');
        }
        sb.append('\n');
        sb.append("Hashtags: ").append(v.getHashtagsDisplay().isEmpty() ? "(none)" : v.getHashtagsDisplay()).append('\n');
        sb.append("URL: ").append(v.getUrl()).append("\n\n");
        sb.append("Description:\n").append(v.getDescription());

        detailArea.setText(sb.toString());
        detailArea.setCaretPosition(0);
    }

    private void appendLog(String line) {
        if (line == null) {
            return;
        }
        logArea.append(line + "\n");
        logArea.setCaretPosition(logArea.getDocument().getLength());
    }

    private static String shortenVersion(String raw) {
        if (raw == null) {
            return "OK";
        }
        String trimmed = raw.trim();
        return trimmed.length() > 24 ? trimmed.substring(0, 24) : trimmed;
    }

    // Accessors for testing and inspection
    public VideoTableModel getTableModel() {
        return tableModel;
    }

    public EditSettingsPanel getEditSettingsPanel() {
        return editSettingsPanel;
    }

    public AnimatedProgressBar getAnimatedProgressBar() {
        return progressBar;
    }

    public JButton getFetchButton() {
        return fetchButton;
    }

    public JButton getDownloadButton() {
        return downloadButton;
    }

    public JButton getCancelButton() {
        return cancelButton;
    }

    public JTextField getUsernameField() {
        return usernameField;
    }

    public JTextField getSaveFolderField() {
        return saveFolderField;
    }

    public JSpinner getLimitSpinner() {
        return limitSpinner;
    }

    public JTable getVideoTable() {
        return videoTable;
    }

    public JTextArea getDetailArea() {
        return detailArea;
    }

    public JTextArea getLogArea() {
        return logArea;
    }

    javax.swing.JCheckBox getTrackAttributionCheckBox() {
        return trackAttributionCheckBox;
    }

    javax.swing.JCheckBox getSkipDownloadedCheckBox() {
        return skipDownloadedCheckBox;
    }

    javax.swing.JCheckBox getNarrationCheckBox() {
        return narrationCheckBox;
    }

    JTabbedPane getRightTabs() {
        return rightTabs;
    }

    void setShowCompletionDialogs(boolean showCompletionDialogs) {
        this.showCompletionDialogs = showCompletionDialogs;
    }

    /**
     * L&F-safe custom-painted accent button so white label text always renders with crisp contrast
     * regardless of native Windows/System Look & Feel button painting.
     */
    private static final class AccentButton extends JButton {
        private static final long serialVersionUID = 1L;
        private final Color normalColor;
        private final Color hoverColor;
        private final Color pressedColor;
        private final Color disabledBg = new Color(51, 65, 85);
        private final Color disabledFg = new Color(148, 163, 184);

        AccentButton(String text, Color normalColor, Color hoverColor, Color pressedColor) {
            super(text);
            this.normalColor = normalColor;
            this.hoverColor = hoverColor;
            this.pressedColor = pressedColor;
            setFont(getFont().deriveFont(Font.BOLD));
            setForeground(Color.WHITE);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

                Color bg;
                if (!isEnabled()) {
                    bg = disabledBg;
                } else if (getModel().isPressed()) {
                    bg = pressedColor;
                } else if (getModel().isRollover()) {
                    bg = hoverColor;
                } else {
                    bg = normalColor;
                }

                g2.setColor(bg);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 8, 8);

                g2.setFont(getFont());
                FontMetrics fm = g2.getFontMetrics();
                String text = getText() == null ? "" : getText();
                int tx = (getWidth() - fm.stringWidth(text)) / 2;
                int ty = ((getHeight() - fm.getHeight()) / 2) + fm.getAscent();
                g2.setColor(isEnabled() ? getForeground() : disabledFg);
                g2.drawString(text, tx, ty);
            } finally {
                g2.dispose();
            }
        }
    }

    static void applyDarkTheme() {
        try {
            UIManager.put("control", new Color(30, 41, 59));
            UIManager.put("info", new Color(30, 41, 59));
            UIManager.put("nimbusBase", new Color(15, 23, 42));
            UIManager.put("nimbusBlueGrey", new Color(51, 65, 85));
            UIManager.put("nimbusLightBackground", new Color(15, 23, 42));
            UIManager.put("nimbusFocus", new Color(56, 189, 248));
            UIManager.put("nimbusSelectionBackground", new Color(37, 99, 235));
            UIManager.put("nimbusSelectedText", Color.WHITE);
            UIManager.put("text", new Color(226, 232, 240));
            UIManager.put("nimbusDisabledText", new Color(100, 116, 139));
            UIManager.put("Table.alternateRowColor", new Color(22, 32, 52));
            UIManager.put("defaultFont", new Font("Segoe UI", Font.PLAIN, 13));
            for (UIManager.LookAndFeelInfo info : UIManager.getInstalledLookAndFeels()) {
                if ("Nimbus".equals(info.getName())) {
                    UIManager.setLookAndFeel(info.getClassName());
                    return;
                }
            }
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
            // Fall back to default look and feel.
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                applyDarkTheme();
                new TikTokStudioApp().setVisible(true);
            }
        });
    }
}
