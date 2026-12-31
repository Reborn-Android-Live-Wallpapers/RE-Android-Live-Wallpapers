package com.reandroid.wallpaper.polarclock;

import android.content.Context;
import android.util.Log;
import android.util.Xml;

import com.reandroid.utils.AssetLoader;

import org.xmlpull.v1.XmlPullParser;

import java.io.InputStream;
import java.util.Map;

abstract class ClockPalette {
    static void loadAll(Context context, Map<String, ClockPalette> palettes) {
        try (InputStream input = AssetLoader.open(context, "polarclock/data/palettes.xml")) {
            XmlPullParser parser = Xml.newPullParser();
            parser.setInput(input, null);
            for (int event = parser.getEventType();
                    event != XmlPullParser.END_DOCUMENT;
                    event = parser.next()) {
                if (event != XmlPullParser.START_TAG || !"palette".equals(parser.getName()))
                    continue;
                ClockPalette palette = parseXmlPaletteTag(parser);
                if (palette != null && palette.getId() != null)
                    palettes.put(palette.getId(), palette);
            }
        } catch (Exception e) {
            Log.e("PolarClock", "Failed to load palettes", e);
        }
    }

    private static ClockPalette parseXmlPaletteTag(XmlPullParser xrp) {
        String kind = xrp.getAttributeValue(null, "kind");
        if ("cycling".equals(kind)) {
            return CyclingClockPalette.parseXmlPaletteTag(xrp);
        } else {
            return FixedClockPalette.parseXmlPaletteTag(xrp);
        }
    }

    public abstract int getBackgroundColor();

    public abstract int getSecondColor(float forAngle);

    public abstract int getMinuteColor(float forAngle);

    public abstract int getHourColor(float forAngle);

    public abstract int getDayColor(float forAngle);

    public abstract int getMonthColor(float forAngle);

    public abstract String getId();
}
