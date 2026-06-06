/*
 * Copyright (C) 2023 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.server.wallpaper;

import android.os.Environment;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class WallpaperUtils {

    static final String WALLPAPER = "wallpaper_orig";
    static final String WALLPAPER_CROP = "wallpaper";
    static final String WALLPAPER_LOCK_ORIG = "wallpaper_lock_orig";
    static final String WALLPAPER_LOCK_CROP = "wallpaper_lock";
    static final String WALLPAPER_INFO = "wallpaper_info.xml";
    static final String DEFAULT_WALLPAPER_CROP_PREFIX = "default_wallpaper_crop_";
    static final String RECORD_FILE = "decode_record";
    static final String RECORD_LOCK_FILE = "decode_lock_record";
    static final String DEFAULT_CROP_DIR = "wallpapers";

    // All the various per-user state files we need to be aware of
    private static final String[] sPerUserFiles = new String[] {
            WALLPAPER, WALLPAPER_CROP,
            WALLPAPER_LOCK_ORIG, WALLPAPER_LOCK_CROP,
            WALLPAPER_INFO
    };

    /**
     * ID of the current wallpaper, incremented every time anything sets a wallpaper.
     * This is used for external detection of wallpaper update activity.
     */
    private static int sWallpaperId;

    static File getWallpaperDir(int userId) {
        return Environment.getUserSystemDirectory(userId);
    }

    /**
     * Returns the file where a cropped version of the default wallpaper is
     * (or should be) stored.
     */
    static File getDefaultCropFile(int maxSide) {
        return new File(new File(Environment.getDataSystemDirectory(), DEFAULT_CROP_DIR),
                DEFAULT_WALLPAPER_CROP_PREFIX + maxSide);
    }

    /**
     * Returns all cached cropped versions of the default wallpaper.
     */
    static File[] getDefaultCropFiles() {
        File wallpaperDir = new File(Environment.getDataSystemDirectory(), DEFAULT_CROP_DIR);
        return wallpaperDir.listFiles((dir, name) ->
                name.startsWith(DEFAULT_WALLPAPER_CROP_PREFIX));
    }

    /**
     * Deletes all cached cropped versions of the default wallpaper.
     */
    public static void clearDefaultWallpaperCrops() {
        File[] files = getDefaultCropFiles();
        if (files != null) {
            for (File f : files) {
                f.delete();
            }
        }
    }

    /**
     * generate a new wallpaper id
     * should be called with the {@link WallpaperManagerService} lock held
     */
    static int makeWallpaperIdLocked() {
        do {
            ++sWallpaperId;
        } while (sWallpaperId == 0);
        return sWallpaperId;
    }

    /**
     * returns the id of the current wallpaper (the last one that has been set)
     */
    static int getCurrentWallpaperId() {
        return sWallpaperId;
    }

    /**
     * sets the id of the current wallpaper
     * used when a wallpaper with higher id than current is loaded from settings
     */
    static void setCurrentWallpaperId(int id) {
        sWallpaperId = id;
    }

    static List<File> getWallpaperFiles(int userId) {
        File wallpaperDir = getWallpaperDir(userId);
        List<File> result = new ArrayList<File>();
        for (int i = 0; i < sPerUserFiles.length; i++) {
            result.add(new File(wallpaperDir, sPerUserFiles[i]));
        }
        return result;
    }
}
