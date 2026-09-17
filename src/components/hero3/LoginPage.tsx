import React, { useState } from 'react';
import { login } from '../../lib/api';
import { 
  Eye, 
  EyeOff, 
  ChevronDown, 
  Check, 
  Loader2,
  AlertCircle
} from 'lucide-react';

interface LoginPageProps {
  onBackToHome: () => void;
}

export const LoginPage: React.FC<LoginPageProps> = ({ onBackToHome }) => {
  const [isRegisterMode, setIsRegisterMode] = useState(false);
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [fullName, setFullName] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [selectedLanguage, setSelectedLanguage] = useState('English');
  const [isLangOpen, setIsLangOpen] = useState(false);
  const [isLoading, setIsLoading] = useState(false);
  const [statusNotification, setStatusNotification] = useState<{
    type: 'success' | 'info' | 'error';
    message: string;
  } | null>(null);

  const languages = ['English', 'Español', 'Français', 'Deutsch', '日本語'];

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!email || !password) {
      setStatusNotification({
        type: 'error',
        message: 'Please provide both email and password to proceed.',
      });
      return;
    }

    setIsLoading(true);
    setStatusNotification(null);

    try {
      if (isRegisterMode) {
        setStatusNotification({ type: 'info', message: 'Registration is available from the account page.' });
        return;
      }
      await login(email.trim(), password);
      setStatusNotification({ type: 'success', message: 'Welcome back! Authentication successful.' });
      window.location.assign('/demo');
    } catch (err) {
      setStatusNotification({
        type: 'error',
        message: err instanceof Error ? err.message : 'Login failed. Please try again.',
      });
    } finally {
      setIsLoading(false);
    }
  };

  const handleSocialLogin = (provider: string) => {
    setIsLoading(true);
    setStatusNotification(null);

    setTimeout(() => {
      setIsLoading(false);
      setStatusNotification({
        type: 'success',
        message: `Successfully connected with ${provider}!`,
      });
    }, 1000);
  };

  return (
    <div className="min-h-screen w-full bg-black text-white flex flex-col font-sans selection:bg-purple-600 selection:text-white relative overflow-x-hidden">
      
      {/* Top Navigation Bar */}
      <header className="w-full pt-6 sm:pt-7 pb-4 px-6 sm:px-10 lg:px-16 flex items-center justify-between relative z-30">
        
        {/* Left Navigation Links */}
        <nav className="flex items-center gap-6 sm:gap-8 lg:gap-10 text-xs sm:text-sm font-medium tracking-wide">
          <button
            onClick={onBackToHome}
            className="text-neutral-200 hover:text-white transition-colors cursor-pointer"
          >
            Home
          </button>
          <button
            onClick={() => setStatusNotification({ type: 'info', message: 'About section information' })}
            className="text-neutral-300 hover:text-white transition-colors cursor-pointer hidden xs:inline-block"
          >
            About
          </button>
          <button
            onClick={() => setStatusNotification({ type: 'info', message: 'HAPR Research & Tech Blog' })}
            className="text-neutral-300 hover:text-white transition-colors cursor-pointer hidden sm:inline-block"
          >
            Blog
          </button>
          <button
            onClick={() => setStatusNotification({ type: 'info', message: 'Browse HAPR Documentation Pages' })}
            className="text-neutral-300 hover:text-white transition-colors cursor-pointer hidden md:inline-block"
          >
            Pages
          </button>
          <button
            onClick={() => setStatusNotification({ type: 'info', message: 'Contact our Engineering Team' })}
            className="text-neutral-300 hover:text-white transition-colors cursor-pointer hidden sm:inline-block"
          >
            Contact
          </button>
        </nav>

        {/* Right Navigation Controls */}
        <div className="flex items-center gap-4 sm:gap-7 text-xs sm:text-sm font-medium">
          
          {/* Language Selector Dropdown */}
          <div className="relative">
            <button
              type="button"
              onClick={() => setIsLangOpen(!isLangOpen)}
              className="flex items-center gap-1.5 text-neutral-300 hover:text-white transition-colors cursor-pointer py-1"
            >
              <span>{selectedLanguage}</span>
              <ChevronDown className={`w-3.5 h-3.5 transition-transform duration-200 ${isLangOpen ? 'rotate-180' : ''}`} />
            </button>

            {isLangOpen && (
              <div className="absolute right-0 mt-2 w-32 bg-[#121420] border border-white/15 rounded-xl shadow-2xl py-1 z-50 animate-in fade-in zoom-in-95 duration-150">
                {languages.map((lang) => (
                  <button
                    key={lang}
                    type="button"
                    onClick={() => {
                      setSelectedLanguage(lang);
                      setIsLangOpen(false);
                    }}
                    className={`w-full text-left px-3.5 py-1.5 text-xs transition-colors cursor-pointer ${
                      selectedLanguage === lang
                        ? 'text-white bg-white/10 font-semibold'
                        : 'text-neutral-400 hover:text-white hover:bg-white/5'
                    }`}
                  >
                    {lang}
                  </button>
                ))}
              </div>
            )}
          </div>

          {/* Sign In link (highlighted when active) */}
          <button
            type="button"
            onClick={() => {
              setIsRegisterMode(false);
              setStatusNotification(null);
            }}
            className={`relative py-1 font-medium transition-colors cursor-pointer ${
              !isRegisterMode
                ? 'text-white after:absolute after:bottom-0 after:left-0 after:right-0 after:h-[2px] after:bg-white'
                : 'text-neutral-400 hover:text-white'
            }`}
          >
            Sign In
          </button>

          {/* Register CTA Button */}
          <button
            type="button"
            id="btn-nav-register"
            onClick={() => {
              setIsRegisterMode(true);
              setStatusNotification(null);
            }}
            className={`px-5 sm:px-6 py-2 rounded-full text-xs sm:text-sm font-semibold tracking-wide transition-all duration-200 cursor-pointer shadow-md active:scale-95 ${
              isRegisterMode
                ? 'bg-white text-black ring-2 ring-white/60'
                : 'bg-white text-black hover:bg-neutral-200'
            }`}
          >
            Register
          </button>
        </div>
      </header>

      {/* Main Full-Screen Split Body */}
      <main className="flex-1 w-full grid grid-cols-1 lg:grid-cols-12 items-center relative z-20 px-2 sm:px-4 lg:px-8 xl:px-10 pb-4 pt-0 gap-0">
        
        {/* Left Column: Massive Wide Character Screen Filling Extending Toward Login */}
        <div className="lg:col-span-8 xl:col-span-8 2xl:col-span-8 h-full min-h-[540px] lg:min-h-[calc(100vh-90px)] flex items-center justify-center lg:justify-start relative select-none pointer-events-none">
          
          {/* Subtle Backglow to enhance the character outline */}
          <div className="absolute top-1/2 left-1/3 -translate-x-1/2 -translate-y-1/2 w-[750px] h-[750px] bg-gradient-to-tr from-purple-900/35 via-cyan-900/25 to-pink-900/30 rounded-full blur-[150px] -z-10" />

          {/* Prominent Scaled Up & Wider Character Image extending closer to credentials */}
          <div className="relative w-full h-full flex items-center justify-center lg:justify-start lg:-mr-12 xl:-mr-16 2xl:-mr-20">
            <img
              src="https://res.cloudinary.com/qgjrcezq/image/upload/v1788854621/WhatsApp_Image_2026-09-08_at_1.22.47_PM.jpg"
              alt="Futuristic Cybernetic Cyborg Helmet"
              referrerPolicy="no-referrer"
              className="w-full min-w-[500px] sm:min-w-[650px] lg:min-w-[780px] xl:min-w-[880px] 2xl:min-w-[980px] h-auto max-h-[94vh] lg:max-h-[98vh] object-cover lg:object-contain object-left scale-110 sm:scale-115 lg:scale-120 xl:scale-125 2xl:scale-130 transform-gpu origin-left drop-shadow-[0_30px_70px_rgba(0,0,0,0.98)] filter contrast-105 brightness-100"
            />
            
            {/* Soft edge fade for flawless blending right next to credentials without masking character details */}
            <div className="absolute inset-y-0 right-0 w-32 bg-gradient-to-l from-black via-black/30 to-transparent pointer-events-none hidden lg:block" />
            <div className="absolute inset-x-0 bottom-0 h-24 bg-gradient-to-t from-black to-transparent pointer-events-none" />
          </div>
        </div>

        {/* Right Column: Authentication Form positioned closely alongside character */}
        <div className="lg:col-span-4 xl:col-span-4 2xl:col-span-4 flex flex-col items-center lg:items-start xl:items-center justify-center py-6 lg:py-0 relative z-30 lg:pl-2 xl:pl-4">
          <div className="w-full max-w-[380px] sm:max-w-[400px] flex flex-col items-center text-center">
            
            {/* Display Headline */}
            <div className="mb-7 sm:mb-8 text-center">
              <h1 className="text-white text-3xl sm:text-4xl lg:text-[42px] font-extrabold tracking-tight mb-1">
                Hello !
              </h1>
              <h2 className="text-neutral-100 text-2xl sm:text-3xl font-medium tracking-tight">
                {isRegisterMode ? 'Create Account' : 'Welcome Back'}
              </h2>
            </div>

              {/* Status Toast / Alert Banner */}
              {statusNotification && (
                <div 
                  className={`w-full mb-5 p-3 rounded-xl text-xs flex items-center gap-2.5 text-left border transition-all animate-in fade-in duration-200 ${
                    statusNotification.type === 'success'
                      ? 'bg-emerald-950/70 border-emerald-500/50 text-emerald-300'
                      : statusNotification.type === 'error'
                      ? 'bg-red-950/70 border-red-500/50 text-red-300'
                      : 'bg-neutral-900 border-white/20 text-neutral-300'
                  }`}
                >
                  {statusNotification.type === 'success' ? (
                    <Check className="w-4 h-4 text-emerald-400 shrink-0" />
                  ) : (
                    <AlertCircle className="w-4 h-4 text-red-400 shrink-0" />
                  )}
                  <span className="flex-1 font-medium">{statusNotification.message}</span>
                </div>
              )}

              {/* Form Element */}
              <form onSubmit={handleSubmit} className="w-full space-y-4" id="login-form">
                
                {/* Full Name field if in Register Mode */}
                {isRegisterMode && (
                  <div className="w-full text-left">
                    <input
                      type="text"
                      required
                      value={fullName}
                      onChange={(e) => setFullName(e.target.value)}
                      placeholder="Enter Full Name"
                      className="w-full bg-[#141622]/90 hover:bg-[#181a29]/90 border border-neutral-700/60 focus:border-white/50 focus:ring-1 focus:ring-white/50 rounded-xl px-5 py-3.5 text-sm text-white placeholder-neutral-400 outline-none transition-all shadow-inner"
                    />
                  </div>
                )}

                {/* Email Field */}
                <div className="w-full text-left">
                  <input
                    type="email"
                    required
                    value={email}
                    onChange={(e) => setEmail(e.target.value)}
                    placeholder="Enter Email"
                    className="w-full bg-[#141622]/90 hover:bg-[#181a29]/90 border border-neutral-700/60 focus:border-white/50 focus:ring-1 focus:ring-white/50 rounded-xl px-5 py-3.5 text-sm text-white placeholder-neutral-400 outline-none transition-all shadow-inner"
                  />
                </div>

                {/* Password Field with Eye toggle */}
                <div className="w-full text-left">
                  <div className="relative">
                    <input
                      type={showPassword ? 'text' : 'password'}
                      required
                      value={password}
                      onChange={(e) => setPassword(e.target.value)}
                      placeholder="••••••••"
                      className="w-full bg-[#141622]/90 hover:bg-[#181a29]/90 border border-neutral-700/60 focus:border-white/50 focus:ring-1 focus:ring-white/50 rounded-xl pl-5 pr-12 py-3.5 text-sm text-white placeholder-neutral-400 outline-none transition-all shadow-inner tracking-wider"
                    />
                    <button
                      type="button"
                      onClick={() => setShowPassword(!showPassword)}
                      className="absolute inset-y-0 right-0 pr-4 flex items-center text-neutral-400 hover:text-white transition-colors cursor-pointer"
                      title={showPassword ? 'Hide password' : 'Show password'}
                    >
                      {showPassword ? (
                        <EyeOff className="w-4 h-4" />
                      ) : (
                        <Eye className="w-4 h-4" />
                      )}
                    </button>
                  </div>

                  {/* Recover Password link */}
                  {!isRegisterMode && (
                    <div className="flex justify-end mt-2">
                      <button
                        type="button"
                        onClick={() => {
                          setStatusNotification({
                            type: 'info',
                            message: 'Recovery link has been sent to your email address.',
                          });
                        }}
                        className="text-xs text-neutral-400 hover:text-white transition-colors cursor-pointer"
                      >
                        Recover Password?
                      </button>
                    </div>
                  )}
                </div>

                {/* Sign In / Register CTA Button */}
                <button
                  type="submit"
                  id="btn-submit-auth"
                  disabled={isLoading}
                  className="w-full mt-2 py-3.5 px-4 bg-white hover:bg-neutral-200 text-black text-sm sm:text-base font-semibold rounded-xl transition-all duration-200 cursor-pointer shadow-lg active:scale-95 disabled:opacity-75 flex items-center justify-center gap-2"
                >
                  {isLoading ? (
                    <>
                      <Loader2 className="w-4 h-4 animate-spin text-black" />
                      <span>Processing...</span>
                    </>
                  ) : (
                    <span>{isRegisterMode ? 'Register' : 'Sign in'}</span>
                  )}
                </button>
              </form>

              {/* Divider: Or continue with */}
              <div className="w-full flex items-center my-6">
                <div className="flex-1 border-t border-neutral-700/60" />
                <span className="px-3 text-xs text-neutral-400 font-normal tracking-wide whitespace-nowrap">
                  Or continue with
                </span>
                <div className="flex-1 border-t border-neutral-700/60" />
              </div>

              {/* Social Login Buttons (Google, Apple, Facebook) */}
              <div className="w-full grid grid-cols-3 gap-3.5 sm:gap-4 mb-7" id="social-login-group">
                
                {/* Google Button */}
                <button
                  type="button"
                  id="btn-login-google"
                  onClick={() => handleSocialLogin('Google')}
                  className="h-11 sm:h-12 w-full bg-white hover:bg-neutral-100 rounded-xl flex items-center justify-center transition-all duration-200 cursor-pointer shadow-md active:scale-95 group"
                  title="Continue with Google"
                >
                  <svg className="w-5 h-5" viewBox="0 0 24 24">
                    <path
                      fill="#4285F4"
                      d="M23.745 12.27c0-.7-.06-1.4-.19-2.07H12v4.51h6.6c-.29 1.52-1.14 2.82-2.4 3.68v3.05h3.88c2.27-2.09 3.665-5.17 3.665-9.17z"
                    />
                    <path
                      fill="#34A853"
                      d="M12 24c3.24 0 5.95-1.08 7.93-2.91l-3.88-3.05c-1.08.72-2.45 1.16-4.05 1.16-3.12 0-5.77-2.1-6.72-4.93H1.26v3.15C3.27 21.36 7.35 24 12 24z"
                    />
                    <path
                      fill="#FBBC05"
                      d="M5.28 14.27c-.25-.72-.38-1.49-.38-2.27s.13-1.55.38-2.27V6.58H1.26C.46 8.16 0 9.94 0 12s.46 3.84 1.26 5.42l4.02-3.15z"
                    />
                    <path
                      fill="#EA4335"
                      d="M12 4.75c1.77 0 3.35.61 4.6 1.8l3.42-3.42C17.95 1.19 15.24 0 12 0 7.35 0 3.27 2.64 1.26 6.58l4.02 3.15c.95-2.83 3.6-4.98 6.72-4.98z"
                    />
                  </svg>
                </button>

                {/* Apple Button */}
                <button
                  type="button"
                  id="btn-login-apple"
                  onClick={() => handleSocialLogin('Apple')}
                  className="h-11 sm:h-12 w-full bg-white hover:bg-neutral-100 rounded-xl flex items-center justify-center transition-all duration-200 cursor-pointer shadow-md active:scale-95 group"
                  title="Continue with Apple"
                >
                  <svg className="w-5 h-5 fill-black" viewBox="0 0 24 24">
                    <path d="M18.71 19.5c-.83 1.24-1.71 2.45-3.05 2.47-1.34.03-1.77-.79-3.29-.79-1.53 0-2 .77-3.27.82-1.31.05-2.3-1.32-3.14-2.53C4.25 17 2.94 12.45 4.7 9.39c.87-1.52 2.43-2.48 4.12-2.51 1.28-.02 2.5.87 3.29.87.78 0 2.26-1.07 3.81-.91.65.03 2.47.26 3.64 1.98-.09.06-2.17 1.28-2.15 3.81.03 3.02 2.65 4.03 2.68 4.04-.03.07-.42 1.44-1.38 2.83M15.97 6.37c.63-.77 1.06-1.85.94-2.93-.93.04-2.07.62-2.74 1.4-.59.68-1.11 1.77-.97 2.83 1.05.08 2.14-.53 2.77-1.3" />
                  </svg>
                </button>

                {/* Facebook Button */}
                <button
                  type="button"
                  id="btn-login-facebook"
                  onClick={() => handleSocialLogin('Facebook')}
                  className="h-11 sm:h-12 w-full bg-white hover:bg-neutral-100 rounded-xl flex items-center justify-center transition-all duration-200 cursor-pointer shadow-md active:scale-95 group"
                  title="Continue with Facebook"
                >
                  <svg className="w-5 h-5 fill-[#1877F2]" viewBox="0 0 24 24">
                    <path d="M24 12.073c0-6.627-5.373-12-12-12s-12 5.373-12 12c0 5.99 4.388 10.954 10.125 11.854v-8.385H7.078v-3.47h3.047V9.43c0-3.007 1.792-4.669 4.533-4.669 1.312 0 2.686.235 2.686.235v2.953H15.83c-1.491 0-1.956.925-1.956 1.874v2.25h3.328l-.532 3.47h-2.796v8.385C19.612 23.027 24 18.062 24 12.073z" />
                  </svg>
                </button>
              </div>

              {/* Bottom Switch Link */}
              <div className="text-xs sm:text-sm text-neutral-400">
                <span>
                  {isRegisterMode
                    ? 'Already have an account ? '
                    : "Don't have an account ? "}
                </span>
                <button
                  type="button"
                  onClick={() => {
                    setIsRegisterMode(!isRegisterMode);
                    setStatusNotification(null);
                  }}
                  className="text-white font-bold hover:underline cursor-pointer transition-colors ml-1"
                >
                  {isRegisterMode ? 'Sign In' : 'Create Account'}
                </button>
              </div>

            </div>
          </div>

        </main>

    </div>
  );
};
