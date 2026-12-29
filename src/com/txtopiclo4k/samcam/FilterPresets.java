package com.txtopiclo4k.samcam;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.List;

public class FilterPresets {
    public static List<FilterSettings> builtIn() {
        List<FilterSettings> l = new ArrayList<>();
        l.add(new FilterSettings("Оригинал", 0, 0, 0, 0, 0, 0, 0xFF6C7689, 0xFF2E3442));
        l.add(new FilterSettings("Тёплый", 4, 6, 12, 8, 5, 38, 0xFFFFC067, 0xFFA8571E));
        l.add(new FilterSettings("Холодный", 0, 10, 6, 10, 5, -38, 0xFF8FD3FF, 0xFF2B5B8E));
        l.add(new FilterSettings("Моно", 0, 16, -100, 18, 10, 0, 0xFFE0E0E0, 0xFF4A4A4A));
        l.add(new FilterSettings("Сепия", 3, 8, -55, 10, 5, 48, 0xFFD9A15B, 0xFF7A4E24));
        l.add(new FilterSettings("Яркий", 6, 16, 32, 24, 15, 4, 0xFFFF6FB5, 0xFF7B3BE0));
        l.add(new FilterSettings("Плёнка", 5, -12, -16, 12, 8, 12, 0xFFA8E6CF, 0xFF3A6B66));
        l.add(new FilterSettings("Закат", -3, 8, 26, 14, 8, 58, 0xFFFF7A45, 0xFF96274D));
        l.add(new FilterSettings("Матовый", 8, -26, -12, 0, 0, 8, 0xFFD8D2C8, 0xFF6E6A64));
        l.add(new FilterSettings("Ч/Б резкий", -2, 24, -100, 38, 22, 0, 0xFFDADADA, 0xFF2A2A2A));
        l.add(new FilterSettings("Кино", -4, 14, -8, 14, 10, -14, 0xFF6FA8DC, 0xFF1E3A5F));
        return l;
    }

    public static String encode(List<FilterSettings> list) {
        JSONArray arr = new JSONArray();
        for (FilterSettings f : list) {
            try {
                arr.put(new org.json.JSONObject(f.toJson()));
            } catch (JSONException ignored) {
            }
        }
        return arr.toString();
    }

    public static List<FilterSettings> decode(String json) {
        List<FilterSettings> out = new ArrayList<>();
        if (json == null || json.isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                FilterSettings f = FilterSettings.fromJson(arr.optJSONObject(i).toString());
                if (f != null) out.add(f);
            }
        } catch (Exception ignored) {
        }
        return out;
    }
}
