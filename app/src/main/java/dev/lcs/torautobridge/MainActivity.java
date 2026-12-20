package dev.lcs.torautobridge;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.TextUtils;
import android.util.Base64;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

public class MainActivity extends Activity {
    private static final String[] SORTS = {
            "延迟：快 → 慢",
            "延迟：慢 → 快",
            "协议：obfs4 → webtunnel",
            "协议：webtunnel → obfs4",
            "国家 → 延迟"
    };

    private static final String[] FILTERS = {
            "全部", "可用", "超时", "未测", "obfs4", "webtunnel"
    };

    private final List<BridgeItem> items = new ArrayList<>();
    private final List<BridgeItem> visible = new ArrayList<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService single = Executors.newSingleThreadExecutor();
    private final ExecutorService pool = Executors.newFixedThreadPool(8);

    private BridgeAdapter adapter;
    private ListView listView;
    private TextView summaryView;
    private TextView messageView;
    private TextView torStatusView;
    private EditText intervalEdit;
    private Button fetchButton;
    private Button testButton;
    private Button importButton;
    private Spinner sortSpinner;

    private boolean fetching = false;
    private boolean testing = false;
    private int sortMode = 0;

    private final HashSet<String> selected = new HashSet<>();
    private final HashSet<String> activeBridges = new HashSet<>();
    private String query = "";
    private int filterMode = 0;
    private TextView selectionView;
    private CheckBox autoApplyCheck;

    private final BroadcastReceiver updateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || !AlarmScheduler.ACTION_UPDATED.equals(intent.getAction())) return;
            if (testing || fetching) return;
            List<BridgeItem> loaded = BridgeStore.load(MainActivity.this);
            items.clear();
            items.addAll(loaded);
            sortItems();
            refresh();
            message("后台自动拉取：列表已更新");
        }
    };

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(getColor(R.color.primary_dark));
        getWindow().setNavigationBarColor(getColor(R.color.bg));

        Notifications.ensureChannel(this);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !BridgeStore.isNotifAsked(this)) {
            BridgeStore.setNotifAsked(this, true);
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 7);
        }
        sortMode = BridgeStore.loadSortMode(this);
        items.addAll(BridgeStore.load(this));
        buildUi();
        sortSpinner.setSelection(sortMode);
        sortItems();
        refresh();
        message("就绪");
    }

    @Override
    protected void onResume() {
        super.onResume();
        try {
            IntentFilter f = new IntentFilter(AlarmScheduler.ACTION_UPDATED);
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(updateReceiver, f, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(updateReceiver, f);
            }
        } catch (Exception ignored) {
        }
        if (!testing && !fetching) {
            List<BridgeItem> loaded = BridgeStore.load(this);
            items.clear();
            items.addAll(loaded);
            pruneSelection();
            sortItems();
            refresh();
        }
        if (autoApplyCheck != null) {
            autoApplyCheck.setChecked(BridgeStore.loadAutoApply(this));
        }
        checkTorStatus();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try {
            unregisterReceiver(updateReceiver);
        } catch (Exception ignored) {
        }
    }

    // ---------------- UI ----------------

    private Button makeButton(String text, boolean primary) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(13);
        b.setTextColor(primary ? Color.WHITE : getColor(R.color.text));
        b.setBackgroundResource(primary ? R.drawable.bg_button_primary : R.drawable.bg_button_secondary);
        b.setBackgroundTintList(null);
        b.setPadding(dp(8), 0, dp(8), 0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setStateListAnimator(null);
        return b;
    }

    private LinearLayout makeCard() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(10), dp(8), dp(10), dp(8));
        c.setBackgroundResource(R.drawable.bg_card);
        c.setElevation(dp(1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(8), dp(3), dp(8), dp(3));
        c.setLayoutParams(lp);
        return c;
    }

    private LinearLayout.LayoutParams weightParams(float weight, int height, int marginH) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, height, weight);
        lp.setMargins(dp(marginH), 0, dp(marginH), 0);
        return lp;
    }

    private ArrayAdapter<String> makeSpinnerAdapter(final String[] values) {
        return new ArrayAdapter<String>(this, 0, values) {
            private TextView buildView(int position) {
                TextView tv = new TextView(MainActivity.this);
                tv.setText(getItem(position));
                tv.setTextColor(getColor(R.color.text));
                tv.setTextSize(12);
                tv.setSingleLine(true);
                tv.setEllipsize(TextUtils.TruncateAt.END);
                tv.setPadding(dp(2), dp(2), dp(2), dp(2));
                return tv;
            }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                return buildView(position);
            }

            @Override
            public View getDropDownView(int position, View convertView, ViewGroup parent) {
                TextView tv = buildView(position);
                tv.setPadding(dp(12), dp(10), dp(12), dp(10));
                tv.setBackgroundColor(getColor(R.color.card));
                return tv;
            }
        };
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.bg));

        // compact Tor-style bar
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundResource(R.drawable.bg_header);
        header.setPadding(dp(14), dp(9), dp(14), dp(7));
        TextView title = new TextView(this);
        title.setText("Tor 桥管理器");
        title.setTextSize(18);
        title.setTextColor(Color.WHITE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title);
        TextView subtitle = new TextView(this);
        subtitle.setText("Moat · 4 秒测速 · InviZible");
        subtitle.setTextSize(10);
        subtitle.setTextColor(0xFFD8C7E8);
        header.addView(subtitle);
        root.addView(header);

        LinearLayout controls = makeCard();

        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        actionRow.setGravity(Gravity.CENTER_VERTICAL);
        fetchButton = makeButton("拉取桥", true);
        testButton = makeButton("测速", false);
        Button addButton = makeButton("添加", false);
        actionRow.addView(fetchButton, weightParams(1f, dp(36), 3));
        actionRow.addView(testButton, weightParams(1f, dp(36), 3));
        actionRow.addView(addButton, weightParams(1f, dp(36), 3));
        controls.addView(actionRow);

        LinearLayout searchRow = new LinearLayout(this);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        searchLp.topMargin = dp(2);
        final EditText searchEdit = new EditText(this);
        searchEdit.setHint("搜索 IP / 域名 / 国家");
        searchEdit.setTextSize(12);
        searchEdit.setTextColor(getColor(R.color.text));
        searchEdit.setHintTextColor(getColor(R.color.text2));
        searchEdit.setBackgroundResource(R.drawable.bg_edit);
        searchEdit.setBackgroundTintList(null);
        searchEdit.setPadding(dp(6), dp(1), dp(6), dp(1));
        searchEdit.setSingleLine(true);
        searchRow.addView(searchEdit, new LinearLayout.LayoutParams(0, dp(34), 1.0f));

        final Spinner filterSpinner = new Spinner(this);
        filterSpinner.setAdapter(makeSpinnerAdapter(FILTERS));
        LinearLayout.LayoutParams filterLp = new LinearLayout.LayoutParams(dp(82), dp(34));
        filterLp.leftMargin = dp(4);
        searchRow.addView(filterSpinner, filterLp);
        controls.addView(searchRow, searchLp);

        searchEdit.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                query = s == null ? "" : s.toString();
                if (adapter != null) refresh();
            }
        });
        filterSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                filterMode = position;
                if (adapter != null) refresh();
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) {
            }
        });

        LinearLayout sortRow = new LinearLayout(this);
        sortRow.setOrientation(LinearLayout.HORIZONTAL);
        sortRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams sortRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sortRowLp.topMargin = dp(2);
        TextView sortLabel = new TextView(this);
        sortLabel.setText("排序");
        sortLabel.setTextSize(11);
        sortLabel.setTextColor(getColor(R.color.text2));
        sortSpinner = new Spinner(this);
        sortSpinner.setAdapter(makeSpinnerAdapter(SORTS));
        sortRow.addView(sortLabel);
        sortRow.addView(sortSpinner, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));
        controls.addView(sortRow, sortRowLp);

        LinearLayout intervalRow = new LinearLayout(this);
        intervalRow.setOrientation(LinearLayout.HORIZONTAL);
        intervalRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams intervalLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        intervalLp.topMargin = dp(2);
        TextView tvInterval = new TextView(this);
        tvInterval.setText("自动拉取（分，0=关）");
        tvInterval.setTextSize(11);
        tvInterval.setTextColor(getColor(R.color.text2));
        intervalRow.addView(tvInterval, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));

        intervalEdit = new EditText(this);
        intervalEdit.setInputType(InputType.TYPE_CLASS_NUMBER);
        intervalEdit.setGravity(Gravity.CENTER);
        intervalEdit.setTextSize(13);
        intervalEdit.setTextColor(getColor(R.color.text));
        intervalEdit.setBackgroundResource(R.drawable.bg_edit);
        intervalEdit.setBackgroundTintList(null);
        intervalEdit.setPadding(dp(4), dp(1), dp(4), dp(1));
        intervalEdit.setText(String.valueOf(BridgeStore.loadIntervalMinutes(this)));
        intervalRow.addView(intervalEdit, new LinearLayout.LayoutParams(dp(46), dp(34)));

        Button saveButton = makeButton("保存", false);
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(dp(48), dp(34));
        saveLp.leftMargin = dp(4);
        intervalRow.addView(saveButton, saveLp);
        controls.addView(intervalRow, intervalLp);

        autoApplyCheck = new CheckBox(this);
        autoApplyCheck.setText("Tor 不通时自动切最快（需 root）");
        autoApplyCheck.setTextSize(11);
        autoApplyCheck.setTextColor(getColor(R.color.text2));
        autoApplyCheck.setChecked(BridgeStore.loadAutoApply(this));
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        al.topMargin = dp(0);
        controls.addView(autoApplyCheck, al);

        LinearLayout enableRow = new LinearLayout(this);
        enableRow.setOrientation(LinearLayout.HORIZONTAL);
        enableRow.setGravity(Gravity.CENTER_VERTICAL);
        importButton = makeButton("导入 InviZible", true);
        Button enableSelectedButton = makeButton("启用所选", false);
        Button enableFastestButton = makeButton("启用最快", false);
        enableRow.addView(importButton, weightParams(1f, dp(36), 3));
        enableRow.addView(enableSelectedButton, weightParams(1f, dp(36), 3));
        enableRow.addView(enableFastestButton, weightParams(1f, dp(36), 3));
        LinearLayout.LayoutParams enableLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        enableLp.topMargin = dp(6);
        controls.addView(enableRow, enableLp);

        LinearLayout opsRow = new LinearLayout(this);
        opsRow.setOrientation(LinearLayout.HORIZONTAL);
        opsRow.setGravity(Gravity.CENTER_VERTICAL);
        Button readActiveButton = makeButton("读生效桥", false);
        Button geoButton = makeButton("查国家", false);
        Button reloadButton = makeButton("重载Tor", false);
        Button logButton = makeButton("日志", false);
        readActiveButton.setTextSize(10);
        geoButton.setTextSize(10);
        reloadButton.setTextSize(10);
        logButton.setTextSize(10);
        opsRow.addView(readActiveButton, weightParams(1f, dp(32), 2));
        opsRow.addView(geoButton, weightParams(1f, dp(32), 2));
        opsRow.addView(reloadButton, weightParams(1f, dp(32), 2));
        opsRow.addView(logButton, weightParams(1f, dp(32), 2));
        LinearLayout.LayoutParams opsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        opsLp.topMargin = dp(5);
        controls.addView(opsRow, opsLp);
        root.addView(controls);

        LinearLayout statusCard = makeCard();
        torStatusView = new TextView(this);
        torStatusView.setTextSize(11);
        torStatusView.setTypeface(Typeface.DEFAULT_BOLD);
        torStatusView.setText("● 检查 Tor 9050…");
        torStatusView.setTextColor(getColor(R.color.text2));
        statusCard.addView(torStatusView);

        summaryView = new TextView(this);
        summaryView.setTextSize(11);
        summaryView.setTextColor(getColor(R.color.text2));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = dp(2);
        statusCard.addView(summaryView, mlp);

        messageView = new TextView(this);
        messageView.setTextSize(12);
        messageView.setTextColor(getColor(R.color.text));
        LinearLayout.LayoutParams mlp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp2.topMargin = dp(2);
        statusCard.addView(messageView, mlp2);
        root.addView(statusCard);

        LinearLayout selBar = new LinearLayout(this);
        selBar.setOrientation(LinearLayout.HORIZONTAL);
        selBar.setGravity(Gravity.CENTER_VERTICAL);
        selBar.setPadding(dp(12), dp(1), dp(10), dp(1));
        selectionView = new TextView(this);
        selectionView.setText("已选 0");
        selectionView.setTextSize(11);
        selectionView.setTextColor(getColor(R.color.text2));
        selBar.addView(selectionView, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));

        Button selectAllButton = makeButton("全选", false);
        selectAllButton.setTextSize(9);
        Button clearSelectionButton = makeButton("清除", false);
        clearSelectionButton.setTextSize(9);
        Button copySelectedButton = makeButton("复制", false);
        copySelectedButton.setTextSize(9);
        Button shareSelectedButton = makeButton("分享", false);
        shareSelectedButton.setTextSize(9);
        Button deleteSelectedButton = makeButton("删所选", false);
        deleteSelectedButton.setTextSize(9);
        LinearLayout.LayoutParams sbp1 = new LinearLayout.LayoutParams(dp(40), dp(30));
        sbp1.leftMargin = dp(3);
        selBar.addView(selectAllButton, sbp1);
        LinearLayout.LayoutParams sbp2 = new LinearLayout.LayoutParams(dp(40), dp(30));
        sbp2.leftMargin = dp(3);
        selBar.addView(clearSelectionButton, sbp2);
        LinearLayout.LayoutParams sbpCopy = new LinearLayout.LayoutParams(dp(40), dp(30));
        sbpCopy.leftMargin = dp(3);
        selBar.addView(copySelectedButton, sbpCopy);
        LinearLayout.LayoutParams sbpShare = new LinearLayout.LayoutParams(dp(40), dp(30));
        sbpShare.leftMargin = dp(3);
        selBar.addView(shareSelectedButton, sbpShare);
        LinearLayout.LayoutParams sbp3 = new LinearLayout.LayoutParams(dp(52), dp(30));
        sbp3.leftMargin = dp(3);
        selBar.addView(deleteSelectedButton, sbp3);
        root.addView(selBar);

        FrameLayout listFrame = new FrameLayout(this);
        listView = new ListView(this);
        listView.setDivider(null);
        listView.setDividerHeight(0);
        listView.setClipToPadding(false);
        listView.setPadding(0, dp(1), 0, dp(6));
        listFrame.addView(listView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView emptyView = new TextView(this);
        emptyView.setText("还没有桥，点「拉取桥」");
        emptyView.setTextSize(12);
        emptyView.setTextColor(getColor(R.color.text2));
        emptyView.setGravity(Gravity.CENTER);
        listFrame.addView(emptyView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        listView.setEmptyView(emptyView);

        LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f);
        root.addView(listFrame, listLp);

        setContentView(root);

        adapter = new BridgeAdapter();
        listView.setAdapter(adapter);
        listView.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < visible.size()) {
                showBridgeDialog(visible.get(position));
            }
        });
        listView.setOnItemLongClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < visible.size()) {
                copyBridge(visible.get(position));
                return true;
            }
            return false;
        });

        fetchButton.setOnClickListener(v -> startFetch());
        testButton.setOnClickListener(v -> {
            if (items.isEmpty()) {
                message("没有桥，先拉取");
                return;
            }
            List<BridgeItem> sel = selectedItems();
            startTest(sel.isEmpty() ? new ArrayList<>(items) : sel, false);
        });
        addButton.setOnClickListener(v -> showAddDialog());
        selectAllButton.setOnClickListener(v -> {
            for (BridgeItem b : visible) selected.add(b.line);
            refresh();
            updateSelectionBar();
        });
        clearSelectionButton.setOnClickListener(v -> {
            selected.clear();
            refresh();
            updateSelectionBar();
        });
        deleteSelectedButton.setOnClickListener(v -> deleteSelected());
        saveButton.setOnClickListener(v -> saveIntervalFromEdit());
        importButton.setOnClickListener(v -> importToInviZible());
        enableSelectedButton.setOnClickListener(v -> enableSelected());
        enableFastestButton.setOnClickListener(v -> enableFastest());
        readActiveButton.setOnClickListener(v -> readActiveBridges());
        geoButton.setOnClickListener(v -> lookupCountries());
        reloadButton.setOnClickListener(v -> reloadTor());
        logButton.setOnClickListener(v -> showTorLog());
        copySelectedButton.setOnClickListener(v -> copySelectedOrVisible());
        shareSelectedButton.setOnClickListener(v -> shareSelectedOrVisible());
        sortSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                sortMode = position;
                BridgeStore.saveSortMode(MainActivity.this, sortMode);
                sortItems();
                refresh();
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) {
            }
        });
    }

    private void message(String s) {
        messageView.setText(s);
    }

    private void checkTorStatus() {
        new Thread(() -> {
            boolean ok = false;
            Socket s = new Socket();
            try {
                s.connect(new InetSocketAddress("127.0.0.1", 9050), 800);
                ok = true;
            } catch (Exception ignored) {
            } finally {
                try { s.close(); } catch (Exception ignored) {
                }
            }
            final boolean f = ok;
            main.post(() -> {
                if (torStatusView == null) return;
                torStatusView.setText(f ? "● Tor 9050 运行中" : "○ Tor 9050 未运行");
                torStatusView.setTextColor(getColor(f ? R.color.ok : R.color.bad));
            });
        }, "tor-status").start();
    }

    private void saveIntervalFromEdit() {
        String s = intervalEdit.getText().toString().trim();
        int minutes;
        try {
            minutes = Integer.parseInt(s);
        } catch (Exception e) {
            Toast.makeText(this, "请输入整数（0=关闭）", Toast.LENGTH_SHORT).show();
            return;
        }
        if (minutes < 0) minutes = 0;
        if (minutes > 0 && minutes < 5) {
            minutes = 5;
            intervalEdit.setText("5");
            Toast.makeText(this, "最小 5 分钟", Toast.LENGTH_SHORT).show();
        }
        if (minutes > 10080) minutes = 10080;
        boolean autoApply = autoApplyCheck != null && autoApplyCheck.isChecked();
        if (autoApply && minutes == 0) {
            minutes = 5;
            intervalEdit.setText("5");
            Toast.makeText(this, "自动应用需要周期，已设为 5 分钟", Toast.LENGTH_SHORT).show();
        }
        BridgeStore.saveAutoApply(this, autoApply);
        BridgeStore.saveIntervalMinutes(this, minutes);
        AlarmScheduler.schedule(this, minutes);
        if (minutes == 0) {
            message("自动拉取已关闭");
        } else {
            message("自动拉取：每 " + minutes + " 分钟（系统可能延迟执行）");
        }
        updateSummary();
    }

    // ---------------- fetch ----------------

    private void startFetch() {
        if (fetching) return;
        fetching = true;
        fetchButton.setEnabled(false);
        message("正在从 Moat 拉取…");

        single.execute(() -> {
            try {
                List<BridgeItem> fresh = MoatFetcher.fetch();
                main.post(() -> {
                    List<BridgeItem> added = new ArrayList<>();
                    HashSet<String> seen = new HashSet<>();
                    for (BridgeItem b : items) seen.add(b.line);
                    for (BridgeItem f : fresh) {
                        if (seen.add(f.line)) {
                            items.add(f);
                            added.add(f);
                        }
                    }
                    while (items.size() > 300) items.remove(items.size() - 1);
                    BridgeStore.saveLastFetch(this, System.currentTimeMillis());
                    sortItems();
                    BridgeStore.save(this, items);
                    refresh();
                    fetching = false;
                    fetchButton.setEnabled(true);
                    message("拉取完成：本次 " + fresh.size() + " 条，新增 " + added.size()
                            + " 条，共 " + items.size() + " 条");
                    if (!added.isEmpty()) {
                        startTest(added, true);
                    }
                });
            } catch (Exception e) {
                main.post(() -> {
                    fetching = false;
                    fetchButton.setEnabled(true);
                    message("拉取失败：" + e.getMessage());
                });
            }
        });
    }

    // ---------------- latency test ----------------

    private void startTest(List<BridgeItem> target, boolean auto) {
        if (target == null || target.isEmpty()) {
            if (!auto) message("没有可测速的桥");
            return;
        }
        if (testing) {
            if (!auto) message("测速进行中…");
            return;
        }
        testing = true;
        testButton.setEnabled(false);

        for (BridgeItem b : target) {
            b.state = BridgeItem.STATE_UNKNOWN;
            b.latencyMs = -1;
        }
        sortItems();
        refresh();

        final int total = target.size();
        final AtomicInteger left = new AtomicInteger(total);
        message("测速中…（" + total + " 条，超时 4 秒）");

        for (BridgeItem b : target) {
            pool.execute(() -> {
                long ms = BridgeTester.test(b);
                main.post(() -> {
                    if (ms >= 0) {
                        b.state = BridgeItem.STATE_OK;
                        b.latencyMs = ms;
                    } else {
                        b.state = BridgeItem.STATE_TIMEOUT;
                        b.latencyMs = -1;
                    }
                    sortItems();
                    refresh();
                    if (left.decrementAndGet() == 0) {
                        testing = false;
                        testButton.setEnabled(true);
                        BridgeStore.save(this, items);
                        int ok = 0, to = 0;
                        for (BridgeItem x : items) {
                            if (x.state == BridgeItem.STATE_OK) ok++;
                            else if (x.state == BridgeItem.STATE_TIMEOUT) to++;
                        }
                        message("测速完成：可用 " + ok + " 条，超时不可用 " + to + " 条");
                        if (ok == 0 && to > 0) {
                            Notifications.notify(this, "测速完成", "所有桥都超时不可用");
                        }
                    }
                });
            });
        }
    }

    // ---------------- sort / display ----------------

    private int rank(BridgeItem b) {
        if (b.state == BridgeItem.STATE_OK) return 0;
        if (b.state == BridgeItem.STATE_UNKNOWN) return 1;
        return 2;
    }

    private void sortItems() {
        final int mode = sortMode;
        Collections.sort(items, new Comparator<BridgeItem>() {
            @Override
            public int compare(BridgeItem a, BridgeItem b) {
                String ta = a.type == null ? "" : a.type;
                String tb = b.type == null ? "" : b.type;
                String la = a.line == null ? "" : a.line;
                String lb = b.line == null ? "" : b.line;

                if (mode == 4) {
                    String ca = a.country == null ? "" : a.country;
                    String cb = b.country == null ? "" : b.country;
                    boolean ea = ca.isEmpty(), eb = cb.isEmpty();
                    if (ea != eb) return ea ? 1 : -1;
                    int cc = ca.compareTo(cb);
                    if (cc != 0) return cc;
                    int ra = rank(a), rb = rank(b);
                    if (ra != rb) return ra - rb;
                    if (ra == 0) {
                        int d = Long.compare(a.latencyMs, b.latencyMs);
                        if (d != 0) return d;
                    }
                    int pc = ta.compareTo(tb);
                    if (pc != 0) return pc;
                    return la.compareTo(lb);
                }

                if (mode == 2 || mode == 3) {
                    int c = ta.compareTo(tb);
                    if (mode == 3) c = -c;
                    if (c != 0) return c;
                    int ra = rank(a), rb = rank(b);
                    if (ra != rb) return ra - rb;
                    if (ra == 0) {
                        int d = Long.compare(a.latencyMs, b.latencyMs);
                        if (d != 0) return d;
                    }
                    return la.compareTo(lb);
                }

                int ra = rank(a), rb = rank(b);
                if (ra != rb) return ra - rb;
                if (ra == 0) {
                    int d = Long.compare(a.latencyMs, b.latencyMs);
                    if (mode == 1) d = -d;
                    if (d != 0) return d;
                }
                int c = ta.compareTo(tb);
                if (c != 0) return c;
                return la.compareTo(lb);
            }
        });
    }

    private void rebuildVisible() {
        visible.clear();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        for (BridgeItem b : items) {
            if (!matchesFilter(b)) continue;
            if (!q.isEmpty()) {
                String hay = ((b.line == null ? "" : b.line) + " "
                        + (b.country == null ? "" : b.country)).toLowerCase(Locale.ROOT);
                if (!hay.contains(q)) continue;
            }
            visible.add(b);
        }
    }

    private boolean matchesFilter(BridgeItem b) {
        switch (filterMode) {
            case 1: return b.state == BridgeItem.STATE_OK;
            case 2: return b.state == BridgeItem.STATE_TIMEOUT;
            case 3: return b.state == BridgeItem.STATE_UNKNOWN;
            case 4: return "obfs4".equals(b.type);
            case 5: return "webtunnel".equals(b.type);
            default: return true;
        }
    }

    private void refresh() {
        rebuildVisible();
        if (adapter != null) adapter.notifyDataSetChanged();
        updateSummary();
        updateSelectionBar();
    }

    private void updateSummary() {
        int ok = 0, to = 0, unk = 0, ob = 0, wt = 0;
        for (BridgeItem b : items) {
            if (b.state == BridgeItem.STATE_OK) ok++;
            else if (b.state == BridgeItem.STATE_TIMEOUT) to++;
            else unk++;
            if ("obfs4".equals(b.type)) ob++;
            else if ("webtunnel".equals(b.type)) wt++;
        }
        int minutes = BridgeStore.loadIntervalMinutes(this);
        String auto = minutes <= 0 ? "关" : ("每 " + minutes + " 分钟");
        long last = BridgeStore.loadLastFetch(this);
        String lastText = last > 0
                ? new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(new Date(last))
                : "—";
        boolean autoAp = BridgeStore.loadAutoApply(this);
        summaryView.setText("共 " + items.size() + " 条（obfs4 " + ob + " / webtunnel " + wt
                + "） · 可用 " + ok + " · 超时 " + to + " · 未测 " + unk
                + "\n上次拉取：" + lastText + " · 自动拉取：" + auto
                + " · 自动应用：" + (autoAp ? "开" : "关")
                + (activeBridges.isEmpty() ? "" : " · 生效 " + activeBridges.size()));
    }

    private int chipBackground(String type) {
        if ("obfs4".equals(type)) return R.drawable.bg_chip_obfs4;
        if ("webtunnel".equals(type)) return R.drawable.bg_chip_webtunnel;
        return R.drawable.bg_chip_other;
    }

    private int chipTextColor(String type) {
        if ("obfs4".equals(type)) return Color.parseColor("#93C5FD");
        if ("webtunnel".equals(type)) return Color.parseColor("#C4B5FD");
        return Color.parseColor("#D4D4D8");
    }

    private class BridgeAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return visible.size();
        }

        @Override
        public Object getItem(int position) {
            return visible.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            BridgeItem b = visible.get(position);

            LinearLayout outer = new LinearLayout(MainActivity.this);
            outer.setOrientation(LinearLayout.VERTICAL);
            outer.setPadding(dp(8), dp(2), dp(8), dp(2));

            LinearLayout card = new LinearLayout(MainActivity.this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.bg_card);
            card.setPadding(dp(8), dp(6), dp(8), dp(6));

            LinearLayout top = new LinearLayout(MainActivity.this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);

            CheckBox cb = new CheckBox(MainActivity.this);
            cb.setChecked(selected.contains(b.line));
            cb.setFocusable(false);
            cb.setClickable(true);
            cb.setPadding(0, 0, 0, 0);
            cb.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (isChecked) selected.add(b.line);
                else selected.remove(b.line);
                updateSelectionBar();
            });
            top.addView(cb, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView chip = new TextView(MainActivity.this);
            chip.setText(b.type == null ? "?" : b.type);
            chip.setTextSize(10);
            chip.setTypeface(Typeface.DEFAULT_BOLD);
            chip.setTextColor(chipTextColor(b.type));
            chip.setBackgroundResource(chipBackground(b.type));
            chip.setPadding(dp(6), dp(1), dp(6), dp(1));
            top.addView(chip, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            if (activeBridges.contains(b.line)) {
                TextView act = new TextView(MainActivity.this);
                act.setText("生效");
                act.setTextSize(9);
                act.setTypeface(Typeface.DEFAULT_BOLD);
                act.setTextColor(getColor(R.color.ok));
                act.setBackgroundResource(R.drawable.bg_badge_ok);
                act.setPadding(dp(5), dp(1), dp(5), dp(1));
                LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                alp.leftMargin = dp(4);
                top.addView(act, alp);
            }

            TextView endpoint = new TextView(MainActivity.this);
            String ep = b.endpoint();
            String epText = ep == null || ep.isEmpty() ? "?" : ep;
            if (b.country != null && !b.country.isEmpty()) epText = epText + " · " + b.country;
            endpoint.setText(epText);
            endpoint.setTextSize(13);
            endpoint.setTextColor(getColor(R.color.text));
            endpoint.setSingleLine(true);
            endpoint.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
            elp.leftMargin = dp(8);
            top.addView(endpoint, elp);

            TextView badge = new TextView(MainActivity.this);
            badge.setText(b.statusText());
            badge.setTextSize(11);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.leftMargin = dp(6);
            if (b.state == BridgeItem.STATE_OK) {
                badge.setBackgroundResource(R.drawable.bg_badge_ok);
                badge.setTextColor(getColor(R.color.ok));
            } else if (b.state == BridgeItem.STATE_TIMEOUT) {
                badge.setBackgroundResource(R.drawable.bg_badge_bad);
                badge.setTextColor(getColor(R.color.bad));
            } else {
                badge.setBackgroundResource(R.drawable.bg_badge_unknown);
                badge.setTextColor(getColor(R.color.unknown));
            }
            badge.setPadding(dp(6), dp(1), dp(6), dp(1));
            top.addView(badge, blp);
            card.addView(top);

            TextView line = new TextView(MainActivity.this);
            line.setText(b.line);
            line.setTextSize(10);
            line.setTextColor(getColor(R.color.text2));
            line.setSingleLine(true);
            line.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            llp.topMargin = dp(3);
            card.addView(line, llp);

            outer.addView(card, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return outer;
        }
    }

    // ---------------- dialogs / actions ----------------

    private void showBridgeDialog(BridgeItem b) {
        String ep = b.endpoint();
        new AlertDialog.Builder(this)
                .setTitle(b.type + " · " + (ep == null || ep.isEmpty() ? "?" : ep))
                .setMessage(b.line + "\n\n" + b.statusText())
                .setItems(new String[]{"应用到 InviZible", "复制桥行", "分享", "删除"}, (d, which) -> {
                    if (which == 0) {
                        applyBridge(b);
                    } else if (which == 1) {
                        copyBridge(b);
                    } else if (which == 2) {
                        shareBridge(b);
                    } else {
                        deleteBridge(b);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void copySelectedOrVisible() {
        List<BridgeItem> scope = selectedItems();
        if (scope.isEmpty()) scope = new ArrayList<>(visible);
        if (scope.isEmpty()) {
            message("没有可复制的桥");
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (BridgeItem b : scope) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(b.line);
        }
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("bridges", sb.toString()));
            Toast.makeText(this, "已复制 " + scope.size() + " 条桥", Toast.LENGTH_SHORT).show();
        }
    }

    private void shareText(String text, String title) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, text);
        try {
            startActivity(Intent.createChooser(i, title));
        } catch (Exception e) {
            Toast.makeText(this, "无法分享：" + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void shareBridge(BridgeItem b) {
        shareText(b.line, "分享桥");
    }

    private void shareSelectedOrVisible() {
        List<BridgeItem> scope = selectedItems();
        if (scope.isEmpty()) scope = new ArrayList<>(visible);
        if (scope.isEmpty()) {
            message("没有可分享的桥");
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (BridgeItem b : scope) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(b.line);
        }
        shareText(sb.toString(), "分享 " + scope.size() + " 条桥");
    }

    private void readActiveBridges() {
        message("正在读取 InviZible 当前桥…");
        new Thread(() -> {
            try {
                final List<String> list = RootUtil.readActiveBridges();
                main.post(() -> {
                    activeBridges.clear();
                    activeBridges.addAll(list);
                    refresh();
                    message("当前生效 " + list.size() + " 条");
                });
            } catch (Exception e) {
                main.post(() -> message("读取失败：" + e.getMessage()));
            }
        }, "read-active").start();
    }

    private void reloadTor() {
        message("正在重载 Tor…");
        new Thread(() -> {
            try {
                final RootUtil.SuResult r = RootUtil.reloadTor(this);
                main.post(() -> {
                    if (r.rc == 0) {
                        message("已发送 HUP：" + r.out);
                        checkTorStatus();
                    } else {
                        message("重载失败(" + r.rc + ")：" + r.out);
                    }
                });
            } catch (Exception e) {
                main.post(() -> message("重载失败：" + e.getMessage()));
            }
        }, "reload-tor").start();
    }

    private void showTorLog() {
        message("正在读取 Tor 日志…");
        new Thread(() -> {
            try {
                final RootUtil.SuResult r = RootUtil.readTorLog();
                main.post(() -> showLogDialog(r.out, r.rc));
            } catch (Exception e) {
                main.post(() -> message("日志读取失败：" + e.getMessage()));
            }
        }, "tor-log").start();
    }

    private void showLogDialog(String out, int rc) {
        if (out == null || out.trim().isEmpty()) {
            message("日志为空或读取失败（" + rc + "）");
            return;
        }
        ScrollView sv = new ScrollView(this);
        TextView tv = new TextView(this);
        tv.setText(out);
        tv.setTextSize(9);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextColor(getColor(R.color.text));
        tv.setPadding(dp(12), dp(8), dp(12), dp(8));
        sv.addView(tv);
        new AlertDialog.Builder(this)
                .setTitle("Tor 日志（末尾 200 行）")
                .setView(sv)
                .setPositiveButton("关闭", null)
                .show();
    }

    private void lookupCountries() {
        final List<BridgeItem> todo = new ArrayList<>();
        for (BridgeItem b : items) {
            if (b.country == null || b.country.isEmpty()) todo.add(b);
        }
        if (todo.isEmpty()) {
            message("已有国家信息");
            return;
        }
        message("正在查询 " + todo.size() + " 条 IP 国家…");
        final AtomicInteger left = new AtomicInteger(todo.size());
        final AtomicInteger success = new AtomicInteger(0);
        for (BridgeItem b : todo) {
            pool.execute(() -> {
                String c = IpGeo.lookup(b);
                main.post(() -> {
                    if (c != null && !c.isEmpty()) {
                        b.country = c;
                        success.incrementAndGet();
                    }
                    if (left.decrementAndGet() == 0) {
                        BridgeStore.save(this, items);
                        sortItems();
                        refresh();
                        message("国家查询完成：成功 " + success.get() + " / " + todo.size());
                    }
                });
            });
        }
    }

    private void copyBridge(BridgeItem b) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("bridge", b.line));
            Toast.makeText(this, "已复制桥行", Toast.LENGTH_SHORT).show();
        }
    }

    private void deleteBridge(BridgeItem b) {
        if (items.remove(b)) {
            BridgeStore.save(this, items);
            sortItems();
            refresh();
            message("已删除该桥");
        }
    }

    private void showAddDialog() {
        EditText et = new EditText(this);
        et.setHint("粘贴一条桥：obfs4 ... 或 webtunnel ...");
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        et.setMinLines(3);
        et.setBackgroundResource(R.drawable.bg_edit);
        et.setBackgroundTintList(null);
        et.setPadding(dp(10), dp(8), dp(10), dp(8));
        et.setTextSize(13);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(16), dp(8), dp(16), 0);
        box.addView(et, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(this)
                .setTitle("手动添加桥")
                .setView(box)
                .setPositiveButton("添加", (d, w) -> addManualBridge(et.getText().toString()))
                .setNegativeButton("取消", null)
                .show();
    }

    private void addManualBridge(String raw) {
        if (raw == null) return;
        String line = raw.trim();
        if (line.isEmpty()) return;
        int nl = line.indexOf('\n');
        if (nl >= 0) line = line.substring(0, nl).trim();
        String type;
        if (line.startsWith("obfs4 ")) type = "obfs4";
        else if (line.startsWith("webtunnel ")) type = "webtunnel";
        else {
            Toast.makeText(this, "只支持 obfs4 / webtunnel 开头的桥行", Toast.LENGTH_SHORT).show();
            return;
        }
        for (BridgeItem b : items) {
            if (b.line.equals(line)) {
                Toast.makeText(this, "这条桥已经在列表里", Toast.LENGTH_SHORT).show();
                return;
            }
        }
        items.add(new BridgeItem(type, line));
        sortItems();
        BridgeStore.save(this, items);
        refresh();
        message("已手动添加（未测速）");
    }

    // ---------------- selection / enable ----------------

    private List<BridgeItem> selectedItems() {
        List<BridgeItem> out = new ArrayList<>();
        for (BridgeItem b : items) {
            if (selected.contains(b.line)) out.add(b);
        }
        return out;
    }

    private void pruneSelection() {
        Iterator<String> it = selected.iterator();
        while (it.hasNext()) {
            String line = it.next();
            boolean found = false;
            for (BridgeItem b : items) {
                if (b.line.equals(line)) { found = true; break; }
            }
            if (!found) it.remove();
        }
    }

    private void updateSelectionBar() {
        if (selectionView != null) {
            selectionView.setText("已选 " + selected.size() + " · 显示 " + visible.size() + "/" + items.size());
        }
    }

    private void deleteSelected() {
        if (selected.isEmpty()) {
            message("先勾选要删除的桥");
            return;
        }
        Iterator<BridgeItem> it = items.iterator();
        while (it.hasNext()) {
            BridgeItem b = it.next();
            if (selected.contains(b.line)) it.remove();
        }
        selected.clear();
        BridgeStore.save(this, items);
        sortItems();
        refresh();
        message("已删除所选的桥");
    }

    private void enableSelected() {
        final List<BridgeItem> sel = selectedItems();
        if (sel.isEmpty()) {
            message("先勾选要启用的桥（同一种类型）");
            return;
        }
        final String type = sel.get(0).type;
        for (BridgeItem b : sel) {
            if (!type.equals(b.type)) {
                message("一次只能启用同一种类型的桥（obfs4 或 webtunnel）");
                return;
            }
        }
        if (!"obfs4".equals(type) && !"webtunnel".equals(type)) {
            message("不支持的类型：" + type);
            return;
        }
        message("正在检查 InviZible 当前类型…");
        new Thread(() -> {
            try {
                String current = RootUtil.readInviZibleType();
                if (!current.isEmpty() && !current.equals(type)) {
                    main.post(() -> confirmEnableSelected(type, sel, current));
                } else {
                    main.post(() -> doEnableSelected(type, sel));
                }
            } catch (Exception e) {
                main.post(() -> message("读取 InviZible 类型失败：" + e.getMessage()));
            }
        }, "check-type").start();
    }

    private void confirmEnableSelected(String type, List<BridgeItem> sel, String current) {
        new AlertDialog.Builder(this)
                .setTitle("类型不一致")
                .setMessage("InviZible 当前桥类型是 " + current + "，所选是 " + type
                        + "。\n继续后 Tor 会用 " + type + " 桥；请随后在 InviZible 里切换桥类型，"
                        + "否则它的界面可能不匹配，保存时可能覆盖。")
                .setPositiveButton("继续启用", (d, w) -> doEnableSelected(type, sel))
                .setNegativeButton("取消", null)
                .show();
    }

    private void doEnableSelected(String type, List<BridgeItem> sel) {
        message("正在启用所选 " + sel.size() + " 条…");
        new Thread(() -> {
            try {
                List<String> lines = new ArrayList<>();
                for (BridgeItem b : sel) lines.add(b.line);
                RootUtil.SuResult r = RootUtil.applyBridges(this, type, lines);
                main.post(() -> {
                    if (r.rc == 0) {
                        message("已启用 " + sel.size() + " 条 " + type + " 桥，Tor 已重载");
                        checkTorStatus();
                    } else {
                        message("启用失败(" + r.rc + ")：" + r.out);
                    }
                });
            } catch (Exception e) {
                main.post(() -> message("启用失败：" + e.getMessage()));
            }
        }, "enable-selected").start();
    }

    private void enableFastest() {
        message("正在查找最快的桥…");
        new Thread(() -> {
            try {
                final String type = RootUtil.readInviZibleType();
                if (!"obfs4".equals(type) && !"webtunnel".equals(type)) {
                    main.post(() -> message("无法读取 InviZible 当前桥类型（仅支持 obfs4/webtunnel）"));
                    return;
                }
                List<BridgeItem> pool = selectedItems();
                if (pool.isEmpty()) pool = new ArrayList<>(items);
                BridgeItem best = null;
                for (BridgeItem b : pool) {
                    if (!type.equals(b.type) || b.state == BridgeItem.STATE_TIMEOUT) continue;
                    if (best == null) {
                        best = b;
                        continue;
                    }
                    int rb = best.state == BridgeItem.STATE_OK ? 0 : 1;
                    int rn = b.state == BridgeItem.STATE_OK ? 0 : 1;
                    if (rn < rb || (rn == rb && rn == 0 && b.latencyMs < best.latencyMs)) best = b;
                }
                if (best == null) {
                    main.post(() -> message("没有可用的 " + type + " 桥（先测速）"));
                    return;
                }
                final BridgeItem pick = best;
                main.post(() -> message("正在启用最快的 " + type + " 桥…"));
                List<String> one = new ArrayList<>();
                one.add(pick.line);
                RootUtil.SuResult r = RootUtil.applyBridges(this, type, one);
                main.post(() -> {
                    if (r.rc == 0) {
                        message("已启用最快 " + type + " 桥：" + pick.endpoint()
                                + "（" + pick.statusText() + "）");
                        checkTorStatus();
                    } else {
                        message("启用失败(" + r.rc + ")：" + r.out);
                    }
                });
            } catch (Exception e) {
                main.post(() -> message("启用失败：" + e.getMessage()));
            }
        }, "enable-fastest").start();
    }

    // ---------------- root helpers ----------------

    private File ensureScript(String name) throws Exception {
        File script = new File(getFilesDir(), name);
        if (!script.exists()) {
            try (InputStream in = getAssets().open(name);
                 FileOutputStream out = new FileOutputStream(script)) {
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            }
        }
        return script;
    }

    private static class SuResult {
        final int rc;
        final String out;

        SuResult(int rc, String out) {
            this.rc = rc;
            this.out = out;
        }
    }

    private SuResult runSu(String cmd) throws Exception {
        ProcessBuilder pb = new ProcessBuilder("su", "-c", cmd);
        pb.redirectErrorStream(true);
        Process p = pb.start();
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String s;
            while ((s = r.readLine()) != null) sb.append(s).append('\n');
        }
        int rc = p.waitFor();
        return new SuResult(rc, sb.toString().trim());
    }

    private void applyBridge(BridgeItem b) {
        if (!"obfs4".equals(b.type) && !"webtunnel".equals(b.type)) {
            Toast.makeText(this, "只支持 obfs4 / webtunnel", Toast.LENGTH_SHORT).show();
            return;
        }
        message("正在应用到 InviZible…");
        new Thread(() -> {
            try {
                File script = ensureScript("apply_bridge.sh");
                String b64 = Base64.encodeToString(b.line.getBytes(StandardCharsets.UTF_8),
                        Base64.NO_WRAP);
                SuResult r = runSu("sh " + script.getAbsolutePath() + " " + b.type + " " + b64);
                main.post(() -> {
                    if (r.rc == 0) {
                        message("已应用，Tor 已重载（也加入了 InviZible 桥列表）");
                        Toast.makeText(this, "已应用，Tor 已重载", Toast.LENGTH_SHORT).show();
                        checkTorStatus();
                    } else {
                        message("应用失败(" + r.rc + ")：" + r.out);
                        Toast.makeText(this, "应用失败：" + r.out, Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception e) {
                main.post(() -> {
                    message("应用失败：" + e.getMessage());
                    Toast.makeText(this, "应用失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        }, "apply-bridge").start();
    }

    private void importToInviZible() {
        final List<String> lines = new ArrayList<>();
        int skipped = 0;
        List<BridgeItem> sel = selectedItems();
        if (!sel.isEmpty()) {
            for (BridgeItem b : sel) lines.add(b.line);
        } else {
            for (BridgeItem b : items) {
                if (b.state == BridgeItem.STATE_TIMEOUT) {
                    skipped++;
                    continue;
                }
                lines.add(b.line);
            }
        }
        if (lines.isEmpty()) {
            message("没有可导入的桥（全部超时不可用）");
            return;
        }
        final int skippedFinal = skipped;
        message("正在导入 " + lines.size() + " 条到 InviZible…");
        new Thread(() -> {
            try {
                File script = ensureScript("import_bridges.sh");
                File b64file = new File(getFilesDir(), "import.b64");
                String joined = TextUtils.join("\n", lines);
                String b64 = Base64.encodeToString(joined.getBytes(StandardCharsets.UTF_8),
                        Base64.NO_WRAP);
                try (FileOutputStream fo = new FileOutputStream(b64file)) {
                    fo.write(b64.getBytes(StandardCharsets.UTF_8));
                }
                SuResult r = runSu("sh " + script.getAbsolutePath() + " " + b64file.getAbsolutePath());
                main.post(() -> {
                    if (r.rc == 0) {
                        message("已导入 " + lines.size() + " 条（跳过超时 " + skippedFinal
                                + " 条）；打开 InviZible 的桥页面查看");
                        Toast.makeText(this, "已导入 InviZible", Toast.LENGTH_SHORT).show();
                    } else {
                        message("导入失败(" + r.rc + ")：" + r.out);
                        Toast.makeText(this, "导入失败：" + r.out, Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception e) {
                main.post(() -> {
                    message("导入失败：" + e.getMessage());
                    Toast.makeText(this, "导入失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        }, "import-bridges").start();
    }
}
