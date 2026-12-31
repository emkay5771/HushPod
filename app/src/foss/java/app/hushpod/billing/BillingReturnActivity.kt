package app.hushpod.billing

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import app.hushpod.AppActivity

/**
 * Where "Back to HushPod" on hushpod.app/billing leads. It closes the browser page that is open on
 * top of the app, and shows the app as it was. The link says nothing about the payment itself.
 */
class BillingReturnActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(
            Intent(this, AppActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
        finish()
    }
}
