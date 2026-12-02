package com.jme3.gde.core.assets;

import com.jme3.gde.core.util.EditorMessages;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;

/** Describes one prompt; batch settings belong to its caller. */
final class ImportBatchPrompt {

    enum Choice { CURRENT, SAME_TYPE, CANCEL }

    private ImportBatchPrompt() {
    }

    static Choice ask(NotifyDescriptor dialog, boolean hasMoreOfType) {
        String apply = EditorMessages.text("ConvertApplyToSameType");
        if (hasMoreOfType) {
            dialog.setOptions(new Object[]{apply, NotifyDescriptor.OK_OPTION, NotifyDescriptor.CANCEL_OPTION});
        }
        dialog.setValue(NotifyDescriptor.OK_OPTION);
        Object answer = DialogDisplayer.getDefault().notify(dialog);
        if (hasMoreOfType && apply.equals(answer)) {
            return Choice.SAME_TYPE;
        }
        return answer == NotifyDescriptor.OK_OPTION ? Choice.CURRENT : Choice.CANCEL;
    }
}
