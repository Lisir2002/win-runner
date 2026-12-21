package com.winlator.page;

import com.winlator.R;
import com.winlator.XServerDisplayActivity;

/**
 * 触控板帮助独立页。
 */
public class SessionTouchpadHelpPage extends SessionPage {
    public SessionTouchpadHelpPage(XServerDisplayActivity activity) {
        super(activity);
        setPageTitle(R.string.touchpad_help);
        setPageContent(R.layout.session_touchpad_help_page);
    }
}
