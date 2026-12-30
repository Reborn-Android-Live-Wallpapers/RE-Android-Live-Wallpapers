package com.reandroid.wallpaper.weatherwallpapers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.reandroid.weather.WeatherCondition;

import org.junit.Test;

public class SkyRendererTest {

    @Test
    public void oceanSkyCoversTopInPortraitAndLandscape() {
        assertOceanSkyCoverage(800.0f / 1280.0f);
        assertOceanSkyCoverage(1280.0f / 800.0f);
        assertOceanSkyCoverage(9.0f / 21.0f);
    }

    private static void assertOceanSkyCoverage(float aspect) {
        float fillScaleY = Math.max(1.0f, (9.0f / 16.0f) / aspect);
        float verticalProjectionScale = fillScaleY / (float) Math.tan(Math.toRadians(22.5));
        float expectedBottom = 4.7f - 7.0f * fillScaleY;
        SkyDrawer drawer = new SkyDrawer(verticalProjectionScale, expectedBottom);

        new SkyRenderer().drawSkyAndCelestial(
                drawer, WeatherCondition.D2_CLOUDY, 0.5f, 0, 1.25f,
                Math.max(1.0f, aspect), fillScaleY, verticalProjectionScale,
                1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, false);

        assertEquals(2, drawer.skyLayers);
    }

    private static final class SkyDrawer implements SkyRenderer.Drawer {
        private final float verticalProjectionScale;
        private final float expectedBottom;
        private int skyLayers;

        private SkyDrawer(float verticalProjectionScale, float expectedBottom) {
            this.verticalProjectionScale = verticalProjectionScale;
            this.expectedBottom = expectedBottom;
        }

        @Override
        public void drawSpriteRectOneToTwo(int texture, float x, float y, float z,
                float scaleX, float scaleY, float rotation, float alpha) {
            float projectedTop = (y + 2.0f * scaleY) * verticalProjectionScale / -z;
            assertTrue("The sky stops below the top of the viewport", projectedTop >= 0.99999f);
            assertEquals(expectedBottom, y - 2.0f * scaleY, 0.00001f);
            skyLayers++;
        }

        @Override
        public void drawSprite(int texture, float x, float y, float z,
                float scaleX, float scaleY, float rotation, float alpha) {}

        @Override
        public void drawSpriteRectOneToFour(int texture, float x, float y, float z,
                float scaleX, float scaleY, float rotation, float alpha) {}
    }
}
