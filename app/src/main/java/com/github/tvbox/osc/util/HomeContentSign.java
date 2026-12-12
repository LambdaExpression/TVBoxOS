package com.github.tvbox.osc.util;

import com.github.tvbox.osc.bean.AbsSortXml;
import com.github.tvbox.osc.bean.Movie;
import com.github.tvbox.osc.bean.MovieSort;

import java.util.List;

/**
 * 首页分类 / 推荐 / 片单列表的内容指纹。
 * 网络结果与当前画面一致时用来跳过重建，避免加载完成后整页闪一下。
 * 分类栏与推荐列表分开算：推荐变了不应拆掉顶栏 tag。
 */
public final class HomeContentSign {

    private HomeContentSign() {
    }

    /**
     * 仅分类栏指纹（不含推荐片单）。
     *
     * @param absXml 首页 sort 结果，可为 null
     * @return 稳定比较串
     */
    public static String classes(AbsSortXml absXml) {
        if (absXml == null || absXml.classes == null) {
            return sortList(null);
        }
        return sortList(absXml.classes.sortList);
    }

    /**
     * 已调整后的分类列表指纹（含「主页」等），用于 Adapter 是否要改动。
     *
     * @param sorts 分类列表，可为 null
     * @return 稳定比较串
     */
    public static String sortList(List<MovieSort.SortData> sorts) {
        StringBuilder builder = new StringBuilder();
        if (sorts == null) {
            return builder.toString();
        }
        for (MovieSort.SortData sort : sorts) {
            if (sort == null) {
                continue;
            }
            builder.append(nullToEmpty(sort.id)).append('\u0001').append(nullToEmpty(sort.name));
            if (sort.filters != null) {
                for (MovieSort.SortFilter filter : sort.filters) {
                    if (filter == null) {
                        continue;
                    }
                    builder.append('\u0002').append(nullToEmpty(filter.key)).append('=').append(nullToEmpty(filter.name));
                    for (MovieSort.FilterOption option : filter.options()) {
                        if (option == null) {
                            continue;
                        }
                        builder.append('\u0002').append(nullToEmpty(option.name)).append('>').append(nullToEmpty(option.value));
                    }
                }
            }
            builder.append('\n');
        }
        return builder.toString();
    }

    /**
     * 分类栏 + 推荐片单指纹。字段与顺序都参与比较。
     *
     * @param absXml 首页 sort 结果，可为 null
     * @return 稳定比较串；null 时为空串
     */
    public static String sortXml(AbsSortXml absXml) {
        if (absXml == null) {
            return "";
        }
        return classes(absXml) + '|' + videoList(absXml.videoList);
    }

    /**
     * 片单 / 推荐列表指纹（id、名、图、备注）。
     *
     * @param videos 视频列表，可为 null
     * @return 稳定比较串
     */
    public static String videoList(List<Movie.Video> videos) {
        StringBuilder builder = new StringBuilder();
        appendVideos(builder, videos);
        return builder.toString();
    }

    /**
     * 两份列表内容是否一致（含顺序）。
     *
     * @param left  当前已显示
     * @param right 新到的数据
     * @return 一致为 true
     */
    public static boolean sameVideoList(List<Movie.Video> left, List<Movie.Video> right) {
        return videoList(left).equals(videoList(right));
    }

    /**
     * 把视频列表追加进指纹缓冲。
     *
     * @param builder 指纹缓冲，不可为 null
     * @param videos  视频列表，可为 null
     */
    private static void appendVideos(StringBuilder builder, List<Movie.Video> videos) {
        if (builder == null || videos == null) {
            return;
        }
        for (Movie.Video video : videos) {
            if (video == null) {
                continue;
            }
            builder.append(nullToEmpty(video.id)).append('\u0001')
                    .append(nullToEmpty(video.name)).append('\u0001')
                    .append(nullToEmpty(video.pic)).append('\u0001')
                    .append(nullToEmpty(video.note)).append('\n');
        }
    }

    /**
     * null 当成空串，避免指纹里出现 "null" 字面量差异。
     *
     * @param value 原字符串
     * @return 非 null 字符串
     */
    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
