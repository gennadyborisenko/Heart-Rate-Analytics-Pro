package com.heartrateanalytics.pro.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.heartrateanalytics.pro.databinding.ActivityHistoryBinding
import kotlinx.coroutines.launch

class HistoryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHistoryBinding
    private lateinit var viewModel: HistoryViewModel
    private lateinit var adapter: SessionAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityHistoryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        viewModel = ViewModelProvider(this)[HistoryViewModel::class.java]

        binding.toolbarHistory.setNavigationOnClickListener { finish() }

        adapter = SessionAdapter { session ->
            val intent = Intent(this, DetailActivity::class.java).apply {
                putExtra(DetailActivity.EXTRA_SESSION_ID, session.id)
            }
            startActivity(intent)
        }
        binding.rvSessions.layoutManager = LinearLayoutManager(this)
        binding.rvSessions.adapter = adapter

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.sessions.collect { list ->
                    adapter.submitList(list)
                    binding.tvHistoryEmpty.visibility =
                        if (list.isEmpty()) View.VISIBLE else View.GONE
                    binding.rvSessions.visibility =
                        if (list.isEmpty()) View.GONE else View.VISIBLE
                }
            }
        }
    }
}
