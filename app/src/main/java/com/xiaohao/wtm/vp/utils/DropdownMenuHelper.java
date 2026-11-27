package com.xiaohao.wtm.vp.utils;

import android.content.Context;
import android.widget.ArrayAdapter;
import android.widget.Filter;

import androidx.annotation.NonNull;

import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.xiaohao.wtm.vp.R;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 统一初始化 Material 3 Exposed Dropdown Menu，避免 Activity 重建后选项被文本过滤 */
public final class DropdownMenuHelper {
    private DropdownMenuHelper() {
    }

    public static void setItems(@NonNull Context context,
                                @NonNull MaterialAutoCompleteTextView view,
                                @NonNull List<String> items,
                                String selectedValue) {
        // 在视图层级状态恢复之前禁用文本状态保存，避免已选文本重新过滤候选列表
        view.setSaveEnabled(false);
        view.setSaveFromParentEnabled(false);
        view.setThreshold(0);
        ArrayAdapter<String> adapter = new NonFilteringDropdownAdapter(context, items);
        adapter.setDropDownViewResource(R.layout.item_dropdown_popup);
        view.setAdapter(adapter);
        view.setText(selectedValue == null ? "" : selectedValue, false);
    }

    public static void setItems(@NonNull Context context,
                                @NonNull MaterialAutoCompleteTextView view,
                                @NonNull String[] items,
                                String selectedValue) {
        // 在视图层级状态恢复之前禁用文本状态保存，避免已选文本重新过滤候选列表
        view.setSaveEnabled(false);
        view.setSaveFromParentEnabled(false);
        view.setThreshold(0);
        ArrayAdapter<String> adapter = new NonFilteringDropdownAdapter(context, Arrays.asList(items));
        adapter.setDropDownViewResource(R.layout.item_dropdown_popup);
        view.setAdapter(adapter);
        view.setText(selectedValue == null ? "" : selectedValue, false);
    }

    /** 下拉菜单只负责选项选择，不按当前显示文本过滤候选项 */
    private static final class NonFilteringDropdownAdapter extends ArrayAdapter<String> {
        private final List<String> allItems;

        NonFilteringDropdownAdapter(@NonNull Context context, @NonNull List<String> items) {
            super(context, R.layout.item_dropdown, new ArrayList<>(items));
            allItems = new ArrayList<>(items);
        }

        @Override
        public Filter getFilter() {
            return new Filter() {
                @Override
                protected FilterResults performFiltering(CharSequence constraint) {
                    FilterResults results = new FilterResults();
                    results.values = allItems;
                    results.count = allItems.size();
                    return results;
                }

                @Override
                @SuppressWarnings("unchecked")
                protected void publishResults(CharSequence constraint, FilterResults results) {
                    clear();
                    if (results.values != null) {
                        addAll((List<String>) results.values);
                    }
                    notifyDataSetChanged();
                }
            };
        }
    }
}
