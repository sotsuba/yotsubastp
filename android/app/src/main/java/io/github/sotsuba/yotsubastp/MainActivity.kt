package io.github.sotsuba.yotsubastp

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import io.github.sotsuba.yotsubastp.geometry.DefaultStadium
import io.github.sotsuba.yotsubastp.inventory.MockInventory
import io.github.sotsuba.yotsubastp.ui.map.StadiumMapView

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }
        val layout = DefaultStadium.layout()
        findViewById<StadiumMapView>(R.id.stadiumMap).render(layout, MockInventory(layout))
    }
}