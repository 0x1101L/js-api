package org.jsapi.core;

import java.util.Arrays;
import java.util.List;
import java.util.Collections;

/** Portable Bluetooth media signal names and immutable values. */
public final class BluetoothMedia {
    public static final String CONNECTED = "media.bt.connected";
    public static final String PLAYBACK_STATE = "media.bt.playback_state";
    public static final String TRACK = "media.bt.track";
    /** Position is expressed in milliseconds; the OEM unit has not been measured on a vehicle. */
    public static final String POSITION = "media.bt.position";
    public static final String ALBUM_ART = "media.bt.album_art";
    public static final List<String> SIGNALS = Collections.unmodifiableList(Arrays.asList(
            CONNECTED, PLAYBACK_STATE, TRACK, POSITION, ALBUM_ART));
    private BluetoothMedia() { }
    public enum PlaybackState { PLAYING, PAUSED, STOPPED }
    /** Null fields represent metadata not received; duration is milliseconds. */
    public static final class Track {
        public final String title, artist, album;
        public final Long durationMillis;
        public Track(String title, String artist, String album, Long durationMillis) {
            this.title = title; this.artist = artist; this.album = album; this.durationMillis = durationMillis;
        }
    }
    public static final class AlbumArt {
        public enum Kind { NONE, DEFAULT, IMAGE }
        private final Kind kind;
        private final Integer defaultImageNum;
        private final byte[] png;
        private AlbumArt(Kind kind, Integer number, byte[] png) {
            this.kind = kind; this.defaultImageNum = number; this.png = png == null ? null : png.clone();
        }
        public static AlbumArt none() { return new AlbumArt(Kind.NONE, null, null); }
        public static AlbumArt defaultImage(int number) { return new AlbumArt(Kind.DEFAULT, Integer.valueOf(number), null); }
        public static AlbumArt image(byte[] png) {
            if (png == null || png.length == 0) throw new IllegalArgumentException("png must not be empty");
            return new AlbumArt(Kind.IMAGE, null, png);
        }
        public Kind getKind() { return kind; }
        public Integer getDefaultImageNum() { return defaultImageNum; }
        public byte[] getPng() { return png == null ? null : png.clone(); }
    }
}
