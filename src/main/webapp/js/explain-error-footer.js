document.addEventListener('DOMContentLoaded', function () {
  checkBuildStatusAndAddButton();
  const container = document.getElementById('explain-error-container');
  const consoleOutput =
    document.querySelector('#out') ||
    document.querySelector('pre.console-output') ||
    document.querySelector('pre');
  if (container && consoleOutput && consoleOutput.parentNode) {
    consoleOutput.parentNode.insertBefore(container, consoleOutput);
  }
});

let failedStepCount = 0;

function checkBuildStatusAndAddButton() {
  checkBuildStatus(function(buildingStatus, stepCount) {
    failedStepCount = stepCount || 0;
    // Build status 2 is completed and it's UNSTABLE or FAILURE
    if (buildingStatus == 2) {
      // Build is completed, show the button
      addExplainErrorButton();
    } else if (buildingStatus == 1) {
      // Build is still running, check again after a delay
      setTimeout(checkBuildStatusAndAddButton, 5000); // Check every 5 seconds
    }
  });
}

function checkBuildStatus(callback) {
  const container = document.getElementById('explain-error-container');
  const basePath = container.dataset.runUrl
  const rootURL = document.head.getAttribute("data-rooturl");
  const url = rootURL + '/' + basePath + 'console-explain-error/checkBuildStatus';

  const headers = crumb.wrap({
    "Content-Type": "application/x-www-form-urlencoded",
  });

  fetch(url, {
    method: "POST",
    headers: headers,
    body: ""
  })
  .then(response => response.json())
  .then(data => {
    callback(data.buildingStatus, data.failedStepCount || 0);
  })
  .catch(error => {
    console.warn('Error checking build status:', error);
    // If check fails, assume build is complete and show button
    callback(false, 0);
  });
}

function addExplainErrorButton() {
  if (document.querySelector('.explain-error-btn')) {
    return;
  }

  let buttonContainer = null;
  const downloadButtons = Array.from(document.querySelectorAll('a, button')).filter(el => 
    el.textContent && (
      el.textContent.includes('Download') || 
      el.textContent.includes('Copy') || 
      el.textContent.includes('View as plain text')
    )
  );

  if (downloadButtons.length > 0) {
    buttonContainer = downloadButtons[0].parentElement;
  }

  const consoleOutput =
    document.querySelector('#out') ||
    document.querySelector('pre.console-output') ||
    document.querySelector('pre');

  if (!consoleOutput && !buttonContainer) {
    console.warn('Console output element not found');
    setTimeout(function() {
      if (!document.querySelector('.explain-error-btn')) {
        checkBuildStatusAndAddButton();
      }
    }, 3000);
    return;
  }

  const container = document.getElementById('explain-error-container');
  const providerName = container.dataset.providerName;
  const hasExplanation = container.dataset.hasExplanation === 'true';
  const hasMultipleSteps = container.dataset.hasMultipleSteps === 'true';
  const enabled = container.dataset.pluginEnabled === 'true';
  if (!enabled && !hasExplanation) {
      return;
  }

  let buttonText = 'Explain Error';
  if (failedStepCount > 1) {
    buttonText = 'Explain ' + failedStepCount + ' Errors';
  }

  const callback = hasExplanation ? showExistingExplanation : explainConsoleError;
  const explainBtn = createButton(buttonText, 'jenkins-button explain-error-btn', callback, providerName);

  if (buttonContainer) {
    buttonContainer.insertBefore(explainBtn, buttonContainer.firstChild);
    Behaviour.applySubtree(buttonContainer, true);
  } else {
    const container = document.createElement('div');
    container.className = 'explain-error-container';
    container.style.marginBottom = '10px';
    container.appendChild(explainBtn);
    consoleOutput.parentNode.insertBefore(container, consoleOutput);
    Behaviour.applySubtree(container, true);
  }
}

function showExistingExplanation() {
    const container = document.getElementById('explain-error-container');
    container.classList.remove('jenkins-hidden');
}

function createButton(text, className, onClick, providerName) {
  const btn = document.createElement('button');
  btn.textContent = text;
  btn.className = className;
  btn.onclick = function() {
    onClick(false);
  };
  btn.setAttribute("tooltip", "Provider: " + providerName);
  return btn;
}

function explainConsoleError() {
  // First, check if an explanation already exists
    sendExplainRequest(false, true);
}


Behaviour.specify(".eep-generate-new-button", "ExplainErrorView", 0, function(e) {
  e.onclick = function(event) {
      event.preventDefault();
      generateNewExplanation();
  };
});

Behaviour.specify(".eep-close-button", "ExplainErrorView", 0, function(e) {
    e.onclick = function(event) {
        event.preventDefault();
        hideContainer();
    };
});

function generateNewExplanation() {
  clearExplanationContent();
  sendExplainRequest(true, true);
}

function cancelExplanation() {
  hideConfirmationDialog();
}

function sendExplainRequest(forceNew = false, analyzeAll = true) {
  const container = document.getElementById('explain-error-container');
  const basePath = container.dataset.runUrl
  const rootURL = document.head.getAttribute("data-rooturl");
  const url = rootURL + '/' + basePath + 'console-explain-error/explainConsoleError';

  const headers = crumb.wrap({
    "Content-Type": "application/x-www-form-urlencoded",
  });

  // Build request body
  let body = "";
  if (forceNew) body += "forceNew=true&";
  if (analyzeAll) body += "analyzeAll=true";
  body = body.replace(/&$/, "");

  showSpinner();

  fetch(url, {
    method: "POST",
    headers: headers,
    body: body
  })
  .then(response => {
    if (!response.ok) {
      notificationBar.show('Explain failed', notificationBar.ERROR);
    }
    return response.json();
  })
  .then(json => {
    try {
      if (json.status == "success") {
        if (json.multipleSteps && json.steps) {
          showMultiStepExplanation(json.steps, json.providerName, json.url);
        } else {
          showErrorExplanation(json.message, json.providerName, json.url);
        }
      }
      else {
        if (json.status == "warning") {
          notificationBar.show(json.message, notificationBar.WARNING);
        }
        else {
          notificationBar.show(json.message, notificationBar.ERROR);
        }
        hideContainer();
      }
    } catch (e) {
      notificationBar.show(`Error: ${e.message}`, notificationBar.ERROR);
    }
  })
  .catch(error => {
    notificationBar.show(`Error: ${error.message}`, notificationBar.ERROR);
  });
}

function showErrorExplanation(message, providerName, url) {
  const container = document.getElementById('explain-error-container');
  const spinner = document.getElementById('explain-error-spinner');
  const content = document.getElementById('explain-error-content');
  const urlString = document.getElementById('explain-error-url');
  const cardTitle = document.querySelector('.jenkins-card__title');
  const singleView = document.getElementById('explain-error-single');
  const multiView = document.getElementById('explain-error-multi');
  
  cardTitle.firstChild.textContent = `AI Error Explanation (${providerName})`;
  container.classList.remove('jenkins-hidden');
  spinner.classList.add('jenkins-hidden');
  
  singleView.classList.remove('jenkins-hidden');
  multiView.classList.add('jenkins-hidden');
  
  content.textContent = message;
  content.classList.remove('jenkins-hidden');
  urlString.classList.remove('jenkins-hidden');
  urlString.href = url;
}

function showMultiStepExplanation(steps, providerName, overviewUrl) {
  const container = document.getElementById('explain-error-container');
  const spinner = document.getElementById('explain-error-spinner');
  const cardTitle = document.querySelector('.jenkins-card__title');
  const singleView = document.getElementById('explain-error-single');
  const multiView = document.getElementById('explain-error-multi');
  const stepsContainer = document.getElementById('explain-error-steps-container');
  
  cardTitle.firstChild.textContent = `AI Error Explanation (${providerName})`;
  container.classList.remove('jenkins-hidden');
  spinner.classList.add('jenkins-hidden');
  
  singleView.classList.add('jenkins-hidden');
  multiView.classList.remove('jenkins-hidden');
  
  stepsContainer.innerHTML = '';
  
  const header = document.createElement('div');
  header.className = 'jenkins-!-margin-bottom-2';
  header.innerHTML = `<strong>Found ${steps.length} failed step(s):</strong>`;
  stepsContainer.appendChild(header);
  
  steps.forEach(function(step) {
    const stepCard = createStepCard(step);
    stepsContainer.appendChild(stepCard);
  });
}

function createStepCard(step) {
  const card = document.createElement('div');
  card.className = 'eep-step-card jenkins-!-margin-bottom-3';
  card.dataset.nodeId = step.nodeId;
  
  const headerText = step.errorMessage 
    ? `${step.displayName} <span class="jenkins-!-color-danger jenkins-!-font-weight-normal"> - ${escapeHtml(step.errorMessage)}</span>`
    : step.displayName;
  
  card.innerHTML = `
    <div class="eep-step-header jenkins-!-font-weight-bold jenkins-!-margin-bottom-1">
      ${headerText}
    </div>
    <pre class="eep-step-explanation jenkins-!-margin-bottom-1">${escapeHtml(step.explanation || '(No explanation available)')}</pre>
    <a href="${step.url}" class="jenkins-button jenkins-button--small jenkins-!-destructive-color" target="_self">
      View step output
    </a>
  `;
  
  return card;
}

function escapeHtml(text) {
  if (!text) return '';
  const div = document.createElement('div');
  div.textContent = text;
  return div.innerHTML;
}

function showSpinner() {
  const container = document.getElementById('explain-error-container');
  const spinner = document.getElementById('explain-error-spinner');
  container.classList.remove('jenkins-hidden');
  spinner.classList.remove('jenkins-hidden');
}

function hideContainer() {
  const container = document.getElementById('explain-error-container');
  container.classList.add('jenkins-hidden');
}

function clearExplanationContent() {
  const content = document.getElementById('explain-error-content');
  const stepsContainer = document.getElementById('explain-error-steps-container');
  
  if (content) {
    content.classList.add('jenkins-hidden');
    content.textContent = '';
  }
  
  if (stepsContainer) {
    stepsContainer.innerHTML = '';
  }
}
