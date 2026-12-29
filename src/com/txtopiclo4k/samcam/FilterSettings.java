package com.txtopiclo4k.samcam;

import org.json.JSONException;
import org.json.JSONObject;

public class FilterSettings {
    public String name = "Оригинал";
    public int brightness = 0;
    public int contrast = 0;
    public int saturation = 0;
    public int sharpness = 0;
    public int detail = 0;
    public int temperature = 0;
    public int colorA = 0xFF5A6478;
    public int colorB = 0xFF2C3242;
    public boolean custom = false;

    public FilterSettings() {
    }

    public FilterSettings(String name, int brightness, int contrast, int saturation,
                          int sharpness, int detail, int temperature, int colorA, int colorB) {
        this.name = name;
        this.brightness = brightness;
        this.contrast = contrast;
        this.saturation = saturation;
        this.sharpness = sharpness;
        this.detail = detail;
        this.temperature = temperature;
        this.colorA = colorA;
        this.colorB = colorB;
    }

    public FilterSettings copy() {
        FilterSettings f = new FilterSettings(name, brightness, contrast, saturation,
                sharpness, detail, temperature, colorA, colorB);
        f.custom = custom;
        return f;
    }

    public void copyFrom(FilterSettings o) {
        name = o.name;
        brightness = o.brightness;
        contrast = o.contrast;
        saturation = o.saturation;
        sharpness = o.sharpness;
        detail = o.detail;
        temperature = o.temperature;
        colorA = o.colorA;
        colorB = o.colorB;
        custom = o.custom;
    }

    public boolean sameParams(FilterSettings o) {
        return brightness == o.brightness && contrast == o.contrast && saturation == o.saturation
                && sharpness == o.sharpness && detail == o.detail && temperature == o.temperature;
    }

    public String toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("name", name);
            o.put("brightness", brightness);
            o.put("contrast", contrast);
            o.put("saturation", saturation);
            o.put("sharpness", sharpness);
            o.put("detail", detail);
            o.put("temperature", temperature);
            o.put("colorA", colorA);
            o.put("colorB", colorB);
        } catch (JSONException ignored) {
        }
        return o.toString();
    }

    public static FilterSettings fromJson(String s) {
        try {
            JSONObject o = new JSONObject(s);
            FilterSettings f = new FilterSettings();
            f.name = o.optString("name", "Свой");
            f.brightness = o.optInt("brightness", 0);
            f.contrast = o.optInt("contrast", 0);
            f.saturation = o.optInt("saturation", 0);
            f.sharpness = o.optInt("sharpness", 0);
            f.detail = o.optInt("detail", 0);
            f.temperature = o.optInt("temperature", 0);
            f.colorA = o.optInt("colorA", 0xFF7A5CFF);
            f.colorB = o.optInt("colorB", 0xFF2E2460);
            f.custom = true;
            return f;
        } catch (JSONException e) {
            return null;
        }
    }
}
