<script setup>
import { ref } from 'vue'
import EngineViewer from '@/components/3d/EngineViewer.vue'
import ModelViewer from '@/components/3d/ModelViewer.vue'

//  标签页控制
const activeTab = ref('engine')
</script>

<template>
  <div class="page-container">
    <div class="page-header">
      <h2>3D可视化</h2>
      <p class="page-desc">动态引擎 & 3D模型展示</p>
    </div>

    <el-tabs v-model="activeTab" class="demo-tabs">
      <el-tab-pane label="动态引擎" name="engine">
        <div class="scene-container">
          <EngineViewer
              :active="activeTab === 'engine'"
              :auto-rotate="true"
              :rotate-speed="0.3"
          />
        </div>
      </el-tab-pane>

      <el-tab-pane label="3D模型" name="model" lazy>
        <div class="scene-container">
          <ModelViewer
              :active="activeTab === 'model'"
              :auto-rotate="true"
              :rotate-speed="0.3"
          />
        </div>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<style scoped>
.page-container {
  padding: 24px;
  /* 半透明底色：让全局雨滴氛围粒子透出 */
  background: linear-gradient(135deg, rgba(10, 14, 39, 0.55) 0%, rgba(10, 22, 54, 0.55) 100%);
  min-height: 100vh;
}

.page-header {
  margin-bottom: 20px;
}

.page-header h2 {
  font-size: 22px;
  font-weight: 600;
  color: #4a9eff;
  margin: 0 0 6px 0;
}

.page-desc {
  font-size: 13px;
  color: #a0a0a0;
  margin: 0;
}

.demo-tabs {
  background: rgba(255, 255, 255, 0.03);
  border-radius: 12px;
  padding: 20px;
}

.scene-container {
  height: 600px;
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(74, 158, 255, 0.15);
  border-radius: 12px;
  overflow: hidden;
}
</style>
