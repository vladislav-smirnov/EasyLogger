package com.example.sample

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        val result = findViewById<TextView>(R.id.result)
        val sample = Sample()
        findViewById<Button>(R.id.greet).setOnClickListener {
            val greeting = sample.greet("World")
            check(greeting == sample.control("World"))
            result.text = greeting
        }
    }
}
