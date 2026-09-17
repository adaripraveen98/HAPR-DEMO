/**
 * @license
 * SPDX-License-Identifier: Apache-2.0
 */

import React, { useState, useEffect, useRef } from 'react';
import { Play, RotateCcw, Check, Sparkles, ArrowRight } from 'lucide-react';
import { Navbar } from './Navbar';
import { DotPyramid } from './DotPyramid';
import { FeatureCard } from './FeatureCard';
import { InteractiveModal } from './InteractiveModal';

type Hero3LandingProps = {
  onGetStarted: () => void;
  onOpenRoute: (route: '/docs' | '/demo') => void;
};

export default function Hero3Landing({ onGetStarted, onOpenRoute }: Hero3LandingProps) {
  const [activeStep, setActiveStep] = useState<number | null>(null);
  const [completedSteps, setCompletedSteps] = useState<number[]>([]);
  const [isRunning, setIsRunning] = useState<boolean>(false);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const [modalState, setModalState] = useState<{ isOpen: boolean; title: string; description: string }>({
    isOpen: false,
    title: '',
    description: '',
  });
  const videoRef = useRef<HTMLVideoElement>(null);

  useEffect(() => {
    if (videoRef.current) {
      videoRef.current.play().catch(() => {
        // Autoplay policy handled silently
      });
    }
  }, []);

  // Interactive repair execution sequence
  const handleRunRepair = () => {
    if (isRunning) return;
    setIsRunning(true);
    setActiveStep(1);
    setCompletedSteps([]);
    setStatusMessage('Step 1: Selecting benchmark bug Math-70...');

    setTimeout(() => {
      setActiveStep(2);
      setCompletedSteps([1]);
      setStatusMessage('Step 2: Generating adaptive candidate patch...');
    }, 1800);

    setTimeout(() => {
      setActiveStep(3);
      setCompletedSteps([1, 2]);
      setStatusMessage('Step 3: Verifying patch test suite survival...');
    }, 3600);

    setTimeout(() => {
      setActiveStep(null);
      setCompletedSteps([1, 2, 3]);
      setIsRunning(false);
      setStatusMessage('Repair successful: Patch survived all regression tests!');
    }, 5400);
  };

  const handleReset = () => {
    setIsRunning(false);
    setActiveStep(null);
    setCompletedSteps([]);
    setStatusMessage(null);
  };

  const handleOpenModal = (title: string, description: string) => {
    setModalState({ isOpen: true, title, description });
  };

  const handleCloseModal = () => {
    setModalState((prev) => ({ ...prev, isOpen: false }));
  };

  return (
    <div className="min-h-screen bg-transparent text-white flex flex-col selection:bg-[#f4058d] selection:text-white font-sans relative overflow-x-hidden">
      {/* Background Video Layer */}
      <div className="fixed inset-0 w-full h-full -z-10 overflow-hidden pointer-events-none" id="bg-video-container">
        <video
          ref={videoRef}
          id="hero-bg-video"
          src="https://res.cloudinary.com/qgjrcezq/video/upload/v1788856640/kling_20260902_VIDEO_27_0_1.mp4"
          autoPlay
          loop
          muted
          playsInline
          className="w-full h-full object-cover object-center"
        />
        {/* Subtle gradient vignette to maintain high text contrast while keeping video clearly visible */}
        <div className="absolute inset-0 bg-gradient-to-r from-black/50 via-transparent to-black/40 pointer-events-none" />
      </div>

      {/* Top Navigation Bar */}
      <Navbar
        onRunRepair={handleRunRepair}
        onOpenModal={(title, content) => {
          if (title === 'Documentation') onOpenRoute('/docs');
          else if (title === 'Interactive Demo') onOpenRoute('/demo');
          else handleOpenModal(title, content);
        }}
        onGetStarted={onGetStarted}
        isRunning={isRunning}
      />

      {/* Main Hero Container */}
      <main className="flex-1 max-w-[1400px] w-full mx-auto px-6 sm:px-10 lg:px-16 pt-12 sm:pt-16 lg:pt-24 pb-20 flex items-center">
        <div className="w-full grid grid-cols-1 lg:grid-cols-12 gap-12 lg:gap-16 items-center">
          
          {/* Left Column: Bold Headline & CTA Buttons */}
          <div className="lg:col-span-7 flex flex-col justify-center">
            {/* Display Headline */}
            <h1
              id="hero-headline"
              className="text-[44px] sm:text-[62px] md:text-[76px] lg:text-[80px] xl:text-[90px] font-bold tracking-tight leading-[1.06] text-white"
            >
              <div>Don’t just</div>
              <div>generate code.</div>
              <div className="text-[#f4058d]">Prove it can</div>
              <div className="text-[#f4058d]">survive.</div>
            </h1>

            {/* Action Buttons Row */}
            <div className="mt-8 sm:mt-10 flex flex-wrap items-center gap-4" id="hero-actions">
              {/* White Pill: Run repair */}
              <button
                id="btn-run-repair"
                onClick={handleRunRepair}
                disabled={isRunning}
                className="bg-white hover:bg-neutral-100 text-black font-semibold text-sm sm:text-[15px] px-6 sm:px-7 py-3 rounded-full flex items-center gap-2.5 shadow-lg transition-all duration-200 cursor-pointer active:scale-95 disabled:opacity-80"
              >
                <Play className="w-4 h-4 fill-black text-black" />
                <span>{isRunning ? 'Running...' : 'Run repair'}</span>
              </button>

              {/* Magenta Outlined Pill: Reset */}
              <button
                id="btn-reset"
                onClick={handleReset}
                className="border border-[#f4058d] hover:bg-[#f4058d]/10 text-[#f4058d] font-semibold text-sm sm:text-[15px] px-6 sm:px-7 py-3 rounded-full flex items-center gap-2.5 transition-all duration-200 cursor-pointer active:scale-95"
              >
                <RotateCcw className="w-4 h-4" />
                <span>Reset</span>
              </button>

              {/* Get Started CTA Pill */}
              <button
                id="btn-get-started"
                onClick={onGetStarted}
                className="bg-[#f4058d] hover:bg-[#e00480] text-white font-semibold text-sm sm:text-[15px] px-6 sm:px-7 py-3 rounded-full flex items-center gap-2 shadow-[0_0_22px_rgba(244,5,141,0.5)] hover:shadow-[0_0_30px_rgba(244,5,141,0.8)] transition-all duration-200 cursor-pointer active:scale-95 group"
              >
                <span>Get Started</span>
                <ArrowRight className="w-4 h-4 group-hover:translate-x-0.5 transition-transform" />
              </button>
            </div>

            {/* Optional Live Status Feedback */}
            {statusMessage && (
              <div
                id="status-feed"
                className="mt-6 inline-flex items-center gap-2.5 text-xs sm:text-sm font-mono text-neutral-300 bg-neutral-950/80 border border-neutral-800/80 px-4 py-2.5 rounded-xl max-w-lg backdrop-blur-sm"
              >
                {completedSteps.length === 3 ? (
                  <Check className="w-4 h-4 text-emerald-400 shrink-0" />
                ) : (
                  <Sparkles className="w-4 h-4 text-[#f4058d] animate-spin shrink-0" />
                )}
                <span>{statusMessage}</span>
              </div>
            )}
          </div>

          {/* Right Column: Engine Indicator & Structured Step Cards */}
          <div className="lg:col-span-5 flex flex-col justify-center">
            <div className="w-full max-w-[460px] lg:ml-auto space-y-4">
              
              {/* Dot Matrix Pyramid & Engine Label */}
              <div className="flex flex-col items-start mb-2" id="hapr-engine-header">
                {/* 5-row dot matrix pyramid */}
                <DotPyramid isActive={isRunning} />

                {/* HAPR Engine Title */}
                <h2 className="text-white text-2xl sm:text-3xl font-bold tracking-tight mt-3 mb-1">
                  HAPR Engine
                </h2>

                {/* Subtitle */}
                <p className="text-neutral-400 text-xs sm:text-sm font-normal tracking-wide">
                  Interactive Demo • UI Only
                </p>
              </div>

              {/* Stacked Cards: 01, 02, 03 */}
              <div className="space-y-3.5" id="engine-steps-list">
                <FeatureCard
                  id="step-card-01"
                  stepNumber="01"
                  title="SELECT BUG"
                  description="Pick a benchmark bug and press Run. The adaptive controller chooses the next action based on progress."
                  isActive={activeStep === 1}
                  isCompleted={completedSteps.includes(1)}
                  onClick={() => {
                    setActiveStep(1);
                    setStatusMessage('Selected Step 01: Benchmark Bug');
                  }}
                />

                <FeatureCard
                  id="step-card-02"
                  stepNumber="02"
                  title="ADAPTIVE STEPS"
                  description="Lang-6, Math-70, Chart-1 power the generation pipeline with smart operator selection."
                  isActive={activeStep === 2}
                  isCompleted={completedSteps.includes(2)}
                  onClick={() => {
                    setActiveStep(2);
                    setStatusMessage('Selected Step 02: Adaptive Steps');
                  }}
                />

                <FeatureCard
                  id="step-card-03"
                  stepNumber="03"
                  title="RESULTS & TRACE"
                  description="Trace, operator mix and fitness over time — transparency at every step."
                  isActive={activeStep === 3}
                  isCompleted={completedSteps.includes(3)}
                  onClick={() => {
                    setActiveStep(3);
                    setStatusMessage('Selected Step 03: Results & Trace');
                  }}
                />
              </div>
            </div>
          </div>

        </div>
      </main>

      {/* Info Modal for Navbar items */}
      <InteractiveModal
        isOpen={modalState.isOpen}
        onClose={handleCloseModal}
        title={modalState.title}
        description={modalState.description}
      />
    </div>
  );
}

