package tiktoktool;

import javax.swing.table.AbstractTableModel;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Swing TableModel storing fetched TikTok videos with per-row checkbox selection.
 */
public class VideoTableModel extends AbstractTableModel {

    private static final long serialVersionUID = 1L;

    public static final int COL_SELECT = 0;
    public static final int COL_INDEX = 1;
    public static final int COL_TITLE = 2;
    public static final int COL_DESCRIPTION = 3;
    public static final int COL_HASHTAGS = 4;
    public static final int COL_LIKES = 5;
    public static final int COL_SHARES = 6;
    public static final int COL_VIEWS = 7;
    public static final int COL_URL = 8;

    private static final String[] COLUMNS = {
            "Select", "#", "Title", "Description", "Hashtags", "Likes", "Shares", "Views", "URL"
    };

    private static final Class<?>[] COLUMN_TYPES = {
            Boolean.class, Integer.class, String.class, String.class, String.class,
            String.class, String.class, String.class, String.class
    };

    private static final class Row {
        boolean selected;
        final VideoMetadata metadata;

        Row(boolean selected, VideoMetadata metadata) {
            this.selected = selected;
            this.metadata = metadata;
        }
    }

    private final List<Row> rows = new ArrayList<>();

    @Override
    public int getRowCount() {
        return rows.size();
    }

    @Override
    public int getColumnCount() {
        return COLUMNS.length;
    }

    @Override
    public String getColumnName(int column) {
        return COLUMNS[column];
    }

    @Override
    public Class<?> getColumnClass(int columnIndex) {
        return COLUMN_TYPES[columnIndex];
    }

    @Override
    public boolean isCellEditable(int rowIndex, int columnIndex) {
        return columnIndex == COL_SELECT;
    }

    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
        Row row = rows.get(rowIndex);
        VideoMetadata v = row.metadata;
        switch (columnIndex) {
            case COL_SELECT:
                return Boolean.valueOf(row.selected);
            case COL_INDEX:
                return Integer.valueOf(v.getIndex());
            case COL_TITLE:
                return v.getTitle();
            case COL_DESCRIPTION:
                return v.getDescription();
            case COL_HASHTAGS:
                return v.getHashtagsDisplay();
            case COL_LIKES:
                return VideoMetadata.formatCount(v.getLikes());
            case COL_SHARES:
                return VideoMetadata.formatCount(v.getShares());
            case COL_VIEWS:
                return VideoMetadata.formatCount(v.getViews());
            case COL_URL:
                return v.getUrl();
            default:
                return "";
        }
    }

    @Override
    public void setValueAt(Object aValue, int rowIndex, int columnIndex) {
        if (columnIndex == COL_SELECT && rowIndex >= 0 && rowIndex < rows.size()) {
            boolean newVal = Boolean.TRUE.equals(aValue);
            Row row = rows.get(rowIndex);
            if (row.selected != newVal) {
                row.selected = newVal;
                fireTableCellUpdated(rowIndex, columnIndex);
            }
        }
    }

    public void clear() {
        int oldSize = rows.size();
        if (oldSize > 0) {
            rows.clear();
            fireTableRowsDeleted(0, oldSize - 1);
        }
    }

    public void addVideo(VideoMetadata metadata) {
        if (metadata == null) {
            return;
        }
        int idx = rows.size();
        rows.add(new Row(false, metadata));
        fireTableRowsInserted(idx, idx);
    }

    public void setVideos(List<VideoMetadata> videos) {
        rows.clear();
        if (videos != null) {
            for (VideoMetadata v : videos) {
                if (v != null) {
                    rows.add(new Row(false, v));
                }
            }
        }
        fireTableDataChanged();
    }

    public VideoMetadata getVideoAt(int rowIndex) {
        if (rowIndex < 0 || rowIndex >= rows.size()) {
            return null;
        }
        return rows.get(rowIndex).metadata;
    }

    public boolean isSelected(int rowIndex) {
        if (rowIndex < 0 || rowIndex >= rows.size()) {
            return false;
        }
        return rows.get(rowIndex).selected;
    }

    public void setSelected(int rowIndex, boolean selected) {
        setValueAt(Boolean.valueOf(selected), rowIndex, COL_SELECT);
    }

    public void selectAll() {
        setAllSelected(true);
    }

    public void deselectAll() {
        setAllSelected(false);
    }

    private void setAllSelected(boolean selected) {
        if (rows.isEmpty()) {
            return;
        }
        boolean changed = false;
        for (Row row : rows) {
            if (row.selected != selected) {
                row.selected = selected;
                changed = true;
            }
        }
        if (changed) {
            fireTableRowsUpdated(0, rows.size() - 1);
        }
    }

    public int getSelectedCount() {
        int count = 0;
        for (Row row : rows) {
            if (row.selected) {
                count++;
            }
        }
        return count;
    }

    public List<VideoMetadata> getSelectedVideos() {
        List<VideoMetadata> selected = new ArrayList<>();
        for (Row row : rows) {
            if (row.selected) {
                selected.add(row.metadata);
            }
        }
        return Collections.unmodifiableList(selected);
    }

    public List<VideoMetadata> getAllVideos() {
        List<VideoMetadata> all = new ArrayList<>(rows.size());
        for (Row row : rows) {
            all.add(row.metadata);
        }
        return Collections.unmodifiableList(all);
    }
}
