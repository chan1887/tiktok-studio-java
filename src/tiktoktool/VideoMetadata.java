package tiktoktool;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Immutable metadata model for a fetched TikTok video.
 */
public final class VideoMetadata {

    private final int index;
    private final String id;
    private final String title;
    private final String description;
    private final List<String> hashtags;
    private final Long likes;
    private final Long shares;
    private final Long views;
    private final String url;
    private final String uploader;
    private final Integer durationSeconds;

    public VideoMetadata(
            int index,
            String id,
            String title,
            String description,
            List<String> hashtags,
            Long likes,
            Long shares,
            Long views,
            String url,
            String uploader,
            Integer durationSeconds) {
        this.index = index;
        this.id = id == null ? "" : id.trim();
        this.title = title == null ? "" : title.trim();
        String trimmedDesc = description == null ? "" : description.trim();
        this.description = trimmedDesc.isEmpty() ? this.title : trimmedDesc;
        this.hashtags = hashtags == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(hashtags));
        this.likes = likes;
        this.shares = shares;
        this.views = views;
        this.url = url == null ? "" : url.trim();
        this.uploader = uploader == null ? "" : uploader.trim();
        this.durationSeconds = (durationSeconds != null && durationSeconds >= 0) ? durationSeconds : null;
    }

    public int getIndex() {
        return index;
    }

    public String getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public List<String> getHashtags() {
        return hashtags;
    }

    public Long getLikes() {
        return likes;
    }

    public Long getShares() {
        return shares;
    }

    public Long getViews() {
        return views;
    }

    public String getUrl() {
        return url;
    }

    public String getUploader() {
        return uploader;
    }

    public Integer getDurationSeconds() {
        return durationSeconds;
    }

    public String getHashtagsDisplay() {
        return String.join(" ", hashtags);
    }

    public static String formatCount(Long count) {
        if (count == null || count < 0) {
            return "-";
        }
        return String.format(Locale.US, "%,d", count);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof VideoMetadata)) return false;
        VideoMetadata that = (VideoMetadata) o;
        return index == that.index
                && id.equals(that.id)
                && title.equals(that.title)
                && description.equals(that.description)
                && hashtags.equals(that.hashtags)
                && Objects.equals(likes, that.likes)
                && Objects.equals(shares, that.shares)
                && Objects.equals(views, that.views)
                && url.equals(that.url)
                && uploader.equals(that.uploader)
                && Objects.equals(durationSeconds, that.durationSeconds);
    }

    @Override
    public int hashCode() {
        return Objects.hash(index, id, title, description, hashtags, likes, shares, views, url, uploader, durationSeconds);
    }

    @Override
    public String toString() {
        return "VideoMetadata{"
                + "index=" + index
                + ", id='" + id + '\''
                + ", title='" + title + '\''
                + ", url='" + url + '\''
                + '}';
    }
}
