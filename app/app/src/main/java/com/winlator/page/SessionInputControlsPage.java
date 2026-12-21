package com.winlator.page;

import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.Spinner;

import com.winlator.R;
import com.winlator.XServerDisplayActivity;
import com.winlator.inputcontrols.ControlsProfile;
import com.winlator.inputcontrols.InputControlsManager;

import java.util.ArrayList;

/**
 * 输入控件独立页：配置输入方案、触屏控件显示与相对鼠标移动。
 */
public class SessionInputControlsPage extends SessionPage {
    private final XServerDisplayActivity activity;
    private final Spinner sProfile;
    private final CheckBox cbShowTouchscreenControls;
    private final CheckBox cbRelativeMouseMovement;

    public SessionInputControlsPage(XServerDisplayActivity activity) {
        super(activity);
        this.activity = activity;
        setPageTitle(R.string.input_controls);
        setPageContent(R.layout.session_input_controls_page);

        sProfile = findViewById(R.id.SProfile);
        cbShowTouchscreenControls = findViewById(R.id.CBShowTouchscreenControls);
        cbRelativeMouseMovement = findViewById(R.id.CBRelativeMouseMovement);

        loadProfiles();
        cbRelativeMouseMovement.setChecked(activity.getXServer().isRelativeMouseMovement());
        cbShowTouchscreenControls.setChecked(activity.getInputControlsView().isShowTouchscreenControls());

        findViewById(R.id.BTSettings).setOnClickListener((v) -> {
            int position = sProfile.getSelectedItemPosition();
            InputControlsManager inputControlsManager = activity.getInputControlsManager();
            int profileId = position > 0 ? inputControlsManager.getProfiles().get(position - 1).id : 0;
            activity.openInputControlsEditor(profileId, this);
        });

        configureConfirmButton(R.string.ok, this::applySettings);
        configureCancelButton(R.string.cancel);
    }

    /** 重新读取输入方案列表，供从编辑页返回后刷新。 */
    public void loadProfiles() {
        ArrayList<ControlsProfile> profiles = activity.getInputControlsManager().getProfiles(true);
        ArrayList<String> profileItems = new ArrayList<>();
        int selectedPosition = 0;
        profileItems.add("-- " + getContext().getString(R.string.disabled) + " --");
        for (int i = 0; i < profiles.size(); i++) {
            ControlsProfile profile = profiles.get(i);
            if (profile == activity.getInputControlsView().getProfile()) selectedPosition = i + 1;
            profileItems.add(profile.getName());
        }

        sProfile.setAdapter(new ArrayAdapter<>(getContext(), android.R.layout.simple_spinner_dropdown_item, profileItems));
        sProfile.setSelection(selectedPosition);
    }

    private void applySettings() {
        activity.getXServer().setRelativeMouseMovement(cbRelativeMouseMovement.isChecked());
        activity.getInputControlsView().setShowTouchscreenControls(cbShowTouchscreenControls.isChecked());
        int position = sProfile.getSelectedItemPosition();
        if (position > 0) {
            activity.showInputControls(activity.getInputControlsManager().getProfiles().get(position - 1));
        }
        else {
            activity.hideInputControls();
        }
        close();
    }
}
