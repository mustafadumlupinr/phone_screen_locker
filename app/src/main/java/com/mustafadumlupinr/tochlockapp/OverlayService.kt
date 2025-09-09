package com.mustafadumlupinr.tochlockapp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.*
import android.widget.ImageView
import androidx.core.app.NotificationCompat

class OverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var overlayView: View
    private var isLocked = false
    private var volumeKeyPressCount = 0
    private val handler = Handler(Looper.getMainLooper())
    private var volumeKeyRunnable: Runnable? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Log.d("OverlayService", "Service onCreate() called")
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
    }
    
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d("OverlayService", "Service onStartCommand() called")
        
        try {
            // Foreground service için notification oluştur
            Log.d("OverlayService", "Creating notification channel...")
            createNotificationChannel()
            
            Log.d("OverlayService", "Starting foreground service...")
            startForeground(1, createNotification())
            
            Log.d("OverlayService", "Foreground service started successfully")

            // Overlay permission kontrolü
            if (Settings.canDrawOverlays(this)) {
                Log.d("OverlayService", "Overlay permission granted, creating overlay...")
                // 2 saniye bekle sonra overlay oluştur
                Handler(Looper.getMainLooper()).postDelayed({
                    createOverlayView()
                }, 2000)
            } else {
                Log.e("OverlayService", "Overlay permission not granted!")
                // İzin yoksa service'i durdur
                stopSelf()
            }
            
        } catch (e: Exception) {
            Log.e("OverlayService", "Error in onStartCommand: ${e.message}", e)
            // Hata durumunda service'i durdur
            stopSelf()
        }
        
        return START_STICKY
    }
    
    private fun createOverlayView() {
        Log.d("OverlayService", "createOverlayView() called")
        try {
            // Overlay ayarları - butonu ekranın köşesine yerleştir
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                else
                    WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            )
            
            // Butonu sağ üst köşeye yerleştir
            params.gravity = Gravity.TOP or Gravity.END
            params.x = 20
            params.y = 100

            // Floating button
            val inflater = getSystemService(LAYOUT_INFLATER_SERVICE) as LayoutInflater
            overlayView = inflater.inflate(R.layout.overlay_button, null)

            val button = overlayView.findViewById<ImageView>(R.id.lockButton)

            button.setOnClickListener {
                if (!isLocked) {
                    addTouchBlocker()
                    button.setImageResource(R.drawable.ic_lock) // 🔒 kilitle
                    isLocked = true
                } else {
                    removeTouchBlocker()
                    button.setImageResource(R.drawable.ic_lock_open) // 🔓 aç
                    isLocked = false
                }
            }

            button.setOnLongClickListener {
                // Long click için ayrı bir işlev ekleyebiliriz
                true
            }

            // Ekrana ekle
            Log.d("OverlayService", "Adding overlay view to window manager...")
            windowManager.addView(overlayView, params)
            Log.d("OverlayService", "Overlay view added successfully!")
            
        } catch (e: Exception) {
            Log.e("OverlayService", "Error creating overlay view: ${e.message}", e)
            // Overlay oluşturulamadıysa service'i durdur
            stopSelf()
        }
    }

    private var touchBlockerView: View? = null

    private fun addTouchBlocker() {
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        )

        touchBlockerView = View(this).apply {
            setBackgroundColor(0x00000000) // tamamen şeffaf
            isFocusableInTouchMode = true
            
            setOnTouchListener { view, event -> 
                // Buton alanını kontrol et
                val buttonLocation = IntArray(2)
                overlayView.getLocationOnScreen(buttonLocation)
                
                val buttonRect = Rect(
                    buttonLocation[0],
                    buttonLocation[1], 
                    buttonLocation[0] + overlayView.width,
                    buttonLocation[1] + overlayView.height
                )
                
                val touchX = event.rawX.toInt()
                val touchY = event.rawY.toInt()
                
                // Eğer dokunma buton alanındaysa, dokunmayı geçir
                if (buttonRect.contains(touchX, touchY)) {
                    return@setOnTouchListener false
                }
                
                // Diğer dokunmaları engelle
                true
            }
            
            setOnKeyListener { _, keyCode, event ->
                if (isLocked && event.action == KeyEvent.ACTION_DOWN) {
                    when (keyCode) {
                        KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN -> {
                            handleVolumeKeyPress()
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
        }

        windowManager.addView(touchBlockerView, params)
    }

    private fun handleVolumeKeyPress() {
        volumeKeyPressCount++
        
        // Önceki timer'ı iptal et
        volumeKeyRunnable?.let { handler.removeCallbacks(it) }
        
        // 3 saniye içinde 3 kez volume tuşuna basılırsa kilidi aç
        if (volumeKeyPressCount >= 3) {
            unlockScreen()
            volumeKeyPressCount = 0
        } else {
            // 3 saniye sonra sayacı sıfırla
            volumeKeyRunnable = Runnable {
                volumeKeyPressCount = 0
            }
            handler.postDelayed(volumeKeyRunnable!!, 3000)
        }
    }
    
    private fun unlockScreen() {
        if (isLocked) {
            removeTouchBlocker()
            val button = overlayView.findViewById<ImageView>(R.id.lockButton)
            button.setImageResource(R.drawable.ic_lock_open)
            isLocked = false
        }
    }

    private fun removeTouchBlocker() {
        if (touchBlockerView != null) {
            windowManager.removeView(touchBlockerView)
            touchBlockerView = null
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channelId = "touch_lock_service_channel"
            val channelName = "Touch Lock Service"
            val importance = NotificationManager.IMPORTANCE_LOW
            
            val channel = NotificationChannel(channelId, channelName, importance).apply {
                description = "Touch Lock servis bildirimleri"
                setShowBadge(false)
            }
            
            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }
    
    private fun createNotification(): Notification {
        val channelId = "touch_lock_service_channel"
        
        return NotificationCompat.Builder(this, channelId)
            .setContentTitle("Touch Lock Aktif")
            .setContentText("Ekran kilit servisi çalışıyor")
            .setSmallIcon(R.drawable.ic_lock)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    override fun onDestroy() {
        super.onDestroy()
        volumeKeyRunnable?.let { handler.removeCallbacks(it) }
        if (::overlayView.isInitialized) {
            try {
                windowManager.removeView(overlayView)
            } catch (e: Exception) {
                // View zaten kaldırılmış olabilir
            }
        }
        if (touchBlockerView != null) {
            try {
                windowManager.removeView(touchBlockerView)
            } catch (e: Exception) {
                // View zaten kaldırılmış olabilir
            }
            touchBlockerView = null
        }
    }
}