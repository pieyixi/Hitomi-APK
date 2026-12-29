package app.hitomi.ui.splash

import android.content.Intent
import android.os.Bundle
import app.hitomi.R
import app.hitomi.ui.EhActivity
import app.hitomi.ui.MainActivity

class SplashActivity : EhActivity() {
    override fun getThemeResId(theme: Int): Int {
        return R.style.SplashTheme
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.splash_layout)
        val restart = intent?.getBooleanExtra(KEY_RESTART, false) == true
        val launch = Intent(this, MainActivity::class.java)
        if (restart) {
            launch.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            launch.putExtra(KEY_RESTART, true)
        }
        startActivity(launch)
        finish()
    }

    companion object {
        const val KEY_RESTART: String = "restart"
    }
}
